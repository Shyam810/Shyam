require('dotenv').config();

const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const express = require('express');
const helmet = require('helmet');
const cors = require('cors');
const rateLimit = require('express-rate-limit');
const bcrypt = require('bcryptjs');
const jwt = require('jsonwebtoken');
const multer = require('multer');
const { Pool } = require('pg');
const { PDFDocument } = require('pdf-lib');
const QRCode = require('qrcode');

const PORT = Number(process.env.PORT || 4000);
const JWT_SECRET = process.env.JWT_SECRET;
if (!JWT_SECRET || JWT_SECRET.length < 24) {
  console.error('FATAL: JWT_SECRET must be set to a strong random string (>= 24 chars).');
  process.exit(1);
}

const UPLOAD_DIR = path.resolve(process.env.UPLOAD_DIR || './secure_uploads');
fs.mkdirSync(UPLOAD_DIR, { recursive: true });

const pool = new Pool({
  connectionString: process.env.DATABASE_URL,
  ssl: process.env.NODE_ENV === 'production' && process.env.DB_SSL !== 'false'
    ? { rejectUnauthorized: false }
    : false
});

const BW_RATE = Number(process.env.BW_PRICE_PER_PAGE || 2);
const COLOR_RATE = Number(process.env.COLOR_PRICE_PER_PAGE || 10);
const DUPLEX_DISCOUNT = Number(process.env.DUPLEX_DISCOUNT_PERCENT || 10);
const WEB_BASE = (process.env.CUSTOMER_WEB_BASE_URL || 'https://shyamprint.app').replace(/\/+$/, '');
const MAX_BYTES = 25 * 1024 * 1024;

const app = express();
app.use(helmet());
app.use(express.json({ limit: '1mb' }));

const allowedOrigins = (process.env.ALLOWED_ORIGINS || '')
  .split(',')
  .map((s) => s.trim())
  .filter(Boolean);

app.use(cors({
  origin: (origin, cb) => {
    if (!origin || allowedOrigins.length === 0 || allowedOrigins.includes(origin)) {
      return cb(null, true);
    }
    return cb(new Error('Origin not allowed by CORS'));
  },
  credentials: true
}));

app.use('/api/', rateLimit({ windowMs: 15 * 60 * 1000, max: 300 }));
app.use('/api/auth/', rateLimit({ windowMs: 15 * 60 * 1000, max: 25 }));

const storage = multer.diskStorage({
  destination: (_req, _file, cb) => cb(null, UPLOAD_DIR),
  filename: (_req, file, cb) => {
    const ext = path.extname(file.originalname || '').toLowerCase().replace(/[^a-z.]/g, '');
    cb(null, `${Date.now()}_${crypto.randomUUID()}${ext}`);
  }
});

const upload = multer({
  storage,
  limits: { fileSize: MAX_BYTES },
  fileFilter: (_req, file, cb) => {
    const allowed = new Set(['application/pdf', 'image/jpeg', 'image/png']);
    if (!allowed.has(file.mimetype)) {
      return cb(new Error('Only PDF, JPG, and PNG files are allowed.'));
    }
    cb(null, true);
  }
});

function sanitizeFileName(name) {
  return String(name || 'document').replace(/[^a-zA-Z0-9._-]/g, '_').slice(0, 80);
}

function detectMimeByMagicBytes(filePath) {
  const fd = fs.openSync(filePath, 'r');
  try {
    const buf = Buffer.alloc(8);
    const bytesRead = fs.readSync(fd, buf, 0, 8, 0);
    if (bytesRead >= 5 && buf.subarray(0, 5).toString('ascii') === '%PDF-') return 'application/pdf';
    if (bytesRead >= 3 && buf[0] === 0xff && buf[1] === 0xd8 && buf[2] === 0xff) return 'image/jpeg';
    if (
      bytesRead >= 8 &&
      buf[0] === 0x89 && buf[1] === 0x50 && buf[2] === 0x4e && buf[3] === 0x47 &&
      buf[4] === 0x0d && buf[5] === 0x0a && buf[6] === 0x1a && buf[7] === 0x0a
    ) return 'image/png';
    return null;
  } finally {
    fs.closeSync(fd);
  }
}

async function computeSha256(filePath) {
  return new Promise((resolve, reject) => {
    const hash = crypto.createHash('sha256');
    const stream = fs.createReadStream(filePath);
    stream.on('data', (chunk) => hash.update(chunk));
    stream.on('end', () => resolve(hash.digest('hex')));
    stream.on('error', reject);
  });
}

async function countPdfPages(filePath) {
  try {
    const bytes = fs.readFileSync(filePath);
    const pdfDoc = await PDFDocument.load(bytes, { ignoreEncryption: true });
    return Math.max(1, pdfDoc.getPageCount());
  } catch {
    return 1;
  }
}

function resolveSelectedPages(totalPages, mode, customRange) {
  const safeTotal = Math.max(1, totalPages);
  if (mode === 'ODD') {
    return Array.from({ length: safeTotal }, (_, i) => i + 1).filter((p) => p % 2 === 1);
  }
  if (mode === 'EVEN') {
    const evens = Array.from({ length: safeTotal }, (_, i) => i + 1).filter((p) => p % 2 === 0);
    return evens.length ? evens : [1];
  }
  if (mode === 'CUSTOM' && customRange) {
    const out = new Set();
    for (const part of String(customRange).split(',')) {
      const token = part.trim();
      if (token.includes('-')) {
        const [a, b] = token.split('-').map((n) => parseInt(n.trim(), 10));
        if (Number.isFinite(a) && Number.isFinite(b)) {
          const start = Math.max(1, Math.min(a, b));
          const end = Math.min(safeTotal, Math.max(a, b));
          for (let p = start; p <= end; p++) out.add(p);
        }
      } else {
        const p = parseInt(token, 10);
        if (Number.isFinite(p) && p >= 1 && p <= safeTotal) out.add(p);
      }
    }
    return out.size ? Array.from(out).sort((x, y) => x - y) : [1];
  }
  return Array.from({ length: safeTotal }, (_, i) => i + 1);
}

function calculateEstimate({ selectedPages, copies, quantity, colorMode, paperSize, duplexMode }) {
  const base = colorMode === 'COLOR' ? COLOR_RATE : BW_RATE;
  const multiplier = paperSize === 'A3' ? 2.0 : paperSize === 'LEGAL' ? 1.25 : 1.0;
  const gross = selectedPages * copies * quantity * base * multiplier;
  const finalAmount = duplexMode === 'DOUBLE' && selectedPages > 1
    ? gross * (1 - DUPLEX_DISCOUNT / 100)
    : gross;
  return Math.ceil(finalAmount * 100) / 100;
}

function mapOrderRow(row) {
  return {
    orderId: row.order_id,
    shopId: row.shop_id,
    customerName: row.customer_name,
    customerPhone: row.customer_phone,
    documentName: row.document_name,
    mimeType: row.mime_type,
    fileSizeBytes: Number(row.file_size_bytes),
    fileSha256: row.file_sha256,
    totalDocumentPages: Number(row.total_document_pages),
    copies: Number(row.copies),
    quantity: Number(row.quantity),
    pageSelectionMode: row.page_selection_mode,
    customPageRange: row.custom_page_range,
    colorMode: row.color_mode,
    paperSize: row.paper_size,
    duplexMode: row.duplex_mode,
    orientation: row.orientation,
    specialInstructions: row.special_instructions,
    estimatedAmount: Number(row.estimated_amount),
    status: row.status,
    rejectionReason: row.rejection_reason || '',
    approvedBy: row.approved_by || '',
    approvedAt: row.approved_at ? new Date(row.approved_at).getTime() : null,
    printedAt: row.printed_at ? new Date(row.printed_at).getTime() : null,
    completedAt: row.completed_at ? new Date(row.completed_at).getTime() : null,
    createdAt: new Date(row.created_at).getTime(),
    updatedAt: new Date(row.updated_at).getTime()
  };
}

function requireOwner(req, res, next) {
  const header = req.headers.authorization || '';
  if (!header.startsWith('Bearer ')) {
    return res.status(401).json({ error: 'Owner authentication required.' });
  }
  try {
    const payload = jwt.verify(header.slice(7), JWT_SECRET);
    if (payload.role !== 'OWNER' || !payload.sub) {
      return res.status(403).json({ error: 'Owner role required.' });
    }
    req.owner = payload;
    return next();
  } catch {
    return res.status(401).json({ error: 'Invalid or expired owner token.' });
  }
}

// Health Check
app.get('/api/health', (_req, res) => {
  res.json({ status: 'ok', service: 'ShyamPrint API', timestamp: new Date().toISOString() });
});

// Owner Registration
app.post('/api/auth/register-owner', async (req, res) => {
  try {
    const { name, email, password, shopName } = req.body || {};
    if (!name || !email || !password || String(password).length < 6) {
      return res.status(400).json({ error: 'Valid name, email, and password (>= 6 chars) are required.' });
    }
    const cleanEmail = String(email).trim().toLowerCase();
    const ownerId = crypto.randomUUID();
    const hash = await bcrypt.hash(String(password), 12);

    await pool.query(
      `INSERT INTO owners (id, name, email, password_hash, role) VALUES ($1, $2, $3, $4, 'OWNER')`,
      [ownerId, String(name).trim(), cleanEmail, hash]
    );

    const shopId = `SP-SHOP-${crypto.randomBytes(3).toString('hex').toUpperCase()}`;
    const cleanShopName = String(shopName || 'ShyamPrint Main Studio').trim();
    await pool.query(
      `INSERT INTO shops (shop_id, owner_id, name) VALUES ($1, $2, $3)`,
      [shopId, ownerId, cleanShopName]
    );

    const token = jwt.sign({ sub: ownerId, name: String(name).trim(), email: cleanEmail, role: 'OWNER' }, JWT_SECRET, {
      expiresIn: '12h'
    });
    res.status(201).json({
      token,
      owner: { id: ownerId, name: String(name).trim(), email: cleanEmail, role: 'OWNER' },
      shop: { shopId, name: cleanShopName, address: '', phone: '' }
    });
  } catch (err) {
    if (err.code === '23505') {
      return res.status(409).json({ error: 'An owner account with that email already exists.' });
    }
    console.error('register-owner error', err);
    res.status(500).json({ error: 'Unable to register owner.' });
  }
});

// Owner Login
app.post('/api/auth/login', async (req, res) => {
  try {
    const { email, password } = req.body || {};
    const cleanEmail = String(email || '').trim().toLowerCase();
    const ownerRes = await pool.query(`SELECT * FROM owners WHERE email = $1 LIMIT 1`, [cleanEmail]);
    if (ownerRes.rows.length === 0) {
      return res.status(401).json({ error: 'Invalid email or password.' });
    }
    const owner = ownerRes.rows[0];
    const ok = await bcrypt.compare(String(password || ''), owner.password_hash);
    if (!ok) {
      return res.status(401).json({ error: 'Invalid email or password.' });
    }
    const shopRes = await pool.query(
      `SELECT shop_id, name, address, phone FROM shops WHERE owner_id = $1 ORDER BY created_at ASC LIMIT 1`,
      [owner.id]
    );
    const shop = shopRes.rows[0]
      ? { shopId: shopRes.rows[0].shop_id, name: shopRes.rows[0].name, address: shopRes.rows[0].address, phone: shopRes.rows[0].phone }
      : null;

    const token = jwt.sign({ sub: owner.id, name: owner.name, email: owner.email, role: 'OWNER' }, JWT_SECRET, {
      expiresIn: '12h'
    });
    res.json({
      token,
      owner: { id: owner.id, name: owner.name, email: owner.email, role: owner.role },
      shop
    });
  } catch (err) {
    console.error('login error', err);
    res.status(500).json({ error: 'Unable to sign in.' });
  }
});

// Public shop info for Customer Website QR landing
app.get('/api/public/shops/:shopId', async (req, res) => {
  try {
    const result = await pool.query(
      `SELECT shop_id, name, address, phone FROM shops WHERE shop_id = $1 LIMIT 1`,
      [req.params.shopId]
    );
    if (!result.rows.length) return res.status(404).json({ error: 'Shop not found.' });
    const row = result.rows[0];
    res.json({
      shopId: row.shop_id,
      name: row.name,
      address: row.address,
      phone: row.phone,
      pricing: { bwPerPage: BW_RATE, colorPerPage: COLOR_RATE, duplexDiscountPercent: DUPLEX_DISCOUNT }
    });
  } catch {
    res.status(500).json({ error: 'Could not load shop details.' });
  }
});

// Owner shops management
app.get('/api/shops', requireOwner, async (req, res) => {
  const result = await pool.query(
    `SELECT shop_id, name, address, phone FROM shops WHERE owner_id = $1 ORDER BY created_at ASC`,
    [req.owner.sub]
  );
  res.json(result.rows.map((r) => ({ shopId: r.shop_id, name: r.name, address: r.address, phone: r.phone })));
});

app.post('/api/shops', requireOwner, async (req, res) => {
  const { name, address = '', phone = '' } = req.body || {};
  if (!name || String(name).trim().length < 2) {
    return res.status(400).json({ error: 'Shop name is required.' });
  }
  const shopId = `SP-SHOP-${crypto.randomBytes(3).toString('hex').toUpperCase()}`;
  await pool.query(
    `INSERT INTO shops (shop_id, owner_id, name, address, phone) VALUES ($1, $2, $3, $4, $5)`,
    [shopId, req.owner.sub, String(name).trim(), String(address).trim(), String(phone).trim()]
  );
  res.status(201).json({ shopId, name: String(name).trim(), address, phone });
});

app.get('/api/shops/:shopId/qr', async (req, res) => {
  const url = `${WEB_BASE}/?shop=${encodeURIComponent(req.params.shopId)}`;
  const pngBuffer = await QRCode.toBuffer(url, { type: 'png', width: 512, margin: 2, color: { dark: '#231955', light: '#FFFFFF' } });
  res.setHeader('Content-Type', 'image/png');
  res.send(pngBuffer);
});

// Public Customer Order Submission — ALWAYS creates PENDING_APPROVAL!
app.post('/api/orders', upload.single('file'), async (req, res) => {
  const file = req.file;
  try {
    if (!file) return res.status(400).json({ error: 'Please upload a PDF, JPG, or PNG document.' });

    const detectedMime = detectMimeByMagicBytes(file.path);
    if (!detectedMime) {
      fs.unlinkSync(file.path);
      return res.status(400).json({ error: 'File signature validation failed. Only authentic PDF, JPG, or PNG files are accepted.' });
    }

    const {
      shopId, customerName, customerPhone, copies = '1', quantity = '1',
      pageSelectionMode = 'ALL', customPageRange = '', colorMode = 'BW',
      paperSize = 'A4', duplexMode = 'SINGLE', orientation = 'PORTRAIT',
      specialInstructions = ''
    } = req.body || {};

    if (!shopId || !customerName || String(customerName).trim().length < 2 || !customerPhone) {
      fs.unlinkSync(file.path);
      return res.status(400).json({ error: 'Shop ID, customer name, and mobile number are required.' });
    }

    const shopCheck = await pool.query(`SELECT shop_id FROM shops WHERE shop_id = $1`, [shopId]);
    if (!shopCheck.rows.length) {
      fs.unlinkSync(file.path);
      return res.status(404).json({ error: 'Invalid shop QR identifier.' });
    }

    const safeCopies = Math.min(50, Math.max(1, parseInt(copies, 10) || 1));
    const safeQty = Math.min(50, Math.max(1, parseInt(quantity, 10) || 1));
    const safeMode = ['ALL', 'ODD', 'EVEN', 'CUSTOM'].includes(pageSelectionMode) ? pageSelectionMode : 'ALL';
    const safeColor = ['BW', 'COLOR'].includes(colorMode) ? colorMode : 'BW';
    const safeSize = ['A4', 'A3', 'LETTER', 'LEGAL'].includes(paperSize) ? paperSize : 'A4';
    const safeDuplex = ['SINGLE', 'DOUBLE'].includes(duplexMode) ? duplexMode : 'SINGLE';
    const safeOrient = ['PORTRAIT', 'LANDSCAPE'].includes(orientation) ? orientation : 'PORTRAIT';

    const sha256 = await computeSha256(file.path);
    const totalPages = detectedMime === 'application/pdf' ? await countPdfPages(file.path) : 1;
    const selectedPages = resolveSelectedPages(totalPages, safeMode, customPageRange).length;
    const estimate = calculateEstimate({
      selectedPages,
      copies: safeCopies,
      quantity: safeQty,
      colorMode: safeColor,
      paperSize: safeSize,
      duplexMode: safeDuplex
    });

    const stamp = new Date().toISOString().slice(2, 10).replace(/-/g, '');
    const orderId = `SP-${stamp}-${crypto.randomBytes(3).toString('hex').toUpperCase()}`;
    const cleanDocName = sanitizeFileName(file.originalname);

    const inserted = await pool.query(
      `INSERT INTO print_orders (
        order_id, shop_id, customer_name, customer_phone, document_name, stored_filename,
        mime_type, file_size_bytes, file_sha256, total_document_pages, copies, quantity,
        page_selection_mode, custom_page_range, color_mode, paper_size, duplex_mode,
        orientation, special_instructions, estimated_amount, status
      ) VALUES (
        $1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$14,$15,$16,$17,$18,$19,$20,'PENDING_APPROVAL'
      ) RETURNING *`,
      [
        orderId, shopId, String(customerName).trim(), String(customerPhone).trim(),
        cleanDocName, file.filename, detectedMime, file.size, sha256, totalPages,
        safeCopies, safeQty, safeMode, String(customPageRange).trim(), safeColor,
        safeSize, safeDuplex, safeOrient, String(specialInstructions).trim(), estimate
      ]
    );

    await pool.query(
      `INSERT INTO audit_logs (order_id, action, actor, details) VALUES ($1, 'ORDER_SUBMITTED', $2, $3)`,
      [orderId, `Customer: ${String(customerName).trim()}`, `Locked in PENDING_APPROVAL (${cleanDocName})`]
    );

    res.status(201).json(mapOrderRow(inserted.rows[0]));
  } catch (err) {
    if (file && fs.existsSync(file.path)) fs.unlinkSync(file.path);
    console.error('submit order error', err);
    res.status(500).json({ error: err.message || 'Unable to submit print order.' });
  }
});

// Public limited order status tracking (no phone, no document bytes!)
app.get('/api/public/orders/:orderId/status', async (req, res) => {
  const result = await pool.query(
    `SELECT o.order_id, o.status, o.estimated_amount, o.rejection_reason, o.created_at, s.name AS shop_name
     FROM print_orders o JOIN shops s ON s.shop_id = o.shop_id
     WHERE o.order_id = $1 LIMIT 1`,
    [req.params.orderId]
  );
  if (!result.rows.length) return res.status(404).json({ error: 'Order not found.' });
  const r = result.rows[0];
  res.json({
    orderId: r.order_id,
    shopName: r.shop_name,
    status: r.status,
    estimatedAmount: Number(r.estimated_amount),
    rejectionReason: r.status === 'REJECTED' ? r.rejection_reason : '',
    createdAt: new Date(r.created_at).getTime()
  });
});

// Owner: List / Search orders scoped strictly to owner's shops
app.get('/api/orders', requireOwner, async (req, res) => {
  const { shopId, status, q } = req.query;
  const params = [req.owner.sub];
  let where = `WHERE s.owner_id = $1`;
  if (shopId) {
    params.push(String(shopId));
    where += ` AND o.shop_id = $${params.length}`;
  }
  if (status) {
    params.push(String(status));
    where += ` AND o.status = $${params.length}`;
  }
  if (q) {
    params.push(`%${String(q).trim().toLowerCase()}%`);
    where += ` AND (LOWER(o.order_id) LIKE $${params.length} OR LOWER(o.customer_name) LIKE $${params.length} OR LOWER(o.customer_phone) LIKE $${params.length} OR LOWER(o.document_name) LIKE $${params.length})`;
  }

  const ordersRes = await pool.query(
    `SELECT o.* FROM print_orders o JOIN shops s ON s.shop_id = o.shop_id ${where} ORDER BY o.created_at DESC LIMIT 200`,
    params
  );
  const pendingRes = await pool.query(
    `SELECT COUNT(*)::int AS count FROM print_orders o JOIN shops s ON s.shop_id = o.shop_id
     WHERE s.owner_id = $1 AND o.status = 'PENDING_APPROVAL'`,
    [req.owner.sub]
  );
  res.json({
    orders: ordersRes.rows.map(mapOrderRow),
    pendingCount: pendingRes.rows[0]?.count || 0
  });
});

// Owner: Approve order (strictly PENDING_APPROVAL -> APPROVED)
app.post('/api/orders/:orderId/approve', requireOwner, async (req, res) => {
  const updated = await pool.query(
    `UPDATE print_orders o
     SET status = 'APPROVED', approved_by = $2, approved_at = NOW(), updated_at = NOW()
     FROM shops s
     WHERE o.shop_id = s.shop_id AND s.owner_id = $3 AND o.order_id = $1 AND o.status = 'PENDING_APPROVAL'
     RETURNING o.*`,
    [req.params.orderId, req.owner.name, req.owner.sub]
  );
  if (!updated.rows.length) {
    return res.status(409).json({ error: 'Order not found, unauthorized, or not in PENDING_APPROVAL state.' });
  }
  await pool.query(
    `INSERT INTO audit_logs (order_id, action, actor, details) VALUES ($1, 'ORDER_APPROVED', $2, 'Unlocked for printing by owner')`,
    [req.params.orderId, `Owner: ${req.owner.name}`]
  );
  res.json(mapOrderRow(updated.rows[0]));
});

// Owner: Reject order (strictly PENDING_APPROVAL -> REJECTED)
app.post('/api/orders/:orderId/reject', requireOwner, async (req, res) => {
  const reason = String(req.body?.reason || 'Rejected by owner.').trim().slice(0, 300);
  const updated = await pool.query(
    `UPDATE print_orders o
     SET status = 'REJECTED', rejection_reason = $2, approved_by = '', approved_at = NULL, updated_at = NOW()
     FROM shops s
     WHERE o.shop_id = s.shop_id AND s.owner_id = $3 AND o.order_id = $1 AND o.status = 'PENDING_APPROVAL'
     RETURNING o.*`,
    [req.params.orderId, reason, req.owner.sub]
  );
  if (!updated.rows.length) {
    return res.status(409).json({ error: 'Order not found, unauthorized, or not in PENDING_APPROVAL state.' });
  }
  await pool.query(
    `INSERT INTO audit_logs (order_id, action, actor, details) VALUES ($1, 'ORDER_REJECTED', $2, $3)`,
    [req.params.orderId, `Owner: ${req.owner.name}`, `Reason: ${reason}`]
  );
  res.json(mapOrderRow(updated.rows[0]));
});

// Owner: Transition APPROVED -> PRINTING -> COMPLETED
app.post('/api/orders/:orderId/status', requireOwner, async (req, res) => {
  const nextStatus = String(req.body?.status || '').toUpperCase();
  if (!['PRINTING', 'COMPLETED'].includes(nextStatus)) {
    return res.status(400).json({ error: 'Invalid status transition. Use /approve or /reject for approval decisions.' });
  }
  const timestampCol = nextStatus === 'PRINTING' ? 'printed_at' : 'completed_at';
  const updated = await pool.query(
    `UPDATE print_orders o
     SET status = $2, ${timestampCol} = NOW(), updated_at = NOW()
     FROM shops s
     WHERE o.shop_id = s.shop_id AND s.owner_id = $3 AND o.order_id = $1
       AND o.status IN ('APPROVED', 'PRINTING') AND o.approved_at IS NOT NULL
     RETURNING o.*`,
    [req.params.orderId, nextStatus, req.owner.sub]
  );
  if (!updated.rows.length) {
    return res.status(403).json({ error: 'Order must be APPROVED by an owner before printing or completion.' });
  }
  await pool.query(
    `INSERT INTO audit_logs (order_id, action, actor, details) VALUES ($1, $2, $3, 'Status updated by owner')`,
    [req.params.orderId, `STATUS_${nextStatus}`, `Owner: ${req.owner.name}`]
  );
  res.json(mapOrderRow(updated.rows[0]));
});

// STRICT BACKEND PRINT AUTHORIZATION GATE
app.get('/api/orders/:orderId/print-payload', requireOwner, async (req, res) => {
  const result = await pool.query(
    `SELECT o.order_id, o.status, o.approved_by, o.approved_at
     FROM print_orders o JOIN shops s ON s.shop_id = o.shop_id
     WHERE s.owner_id = $1 AND o.order_id = $2 LIMIT 1`,
    [req.owner.sub, req.params.orderId]
  );
  if (!result.rows.length) {
    return res.status(404).json({ error: 'Order not found.' });
  }
  const order = result.rows[0];
  if (!['APPROVED', 'PRINTING'].includes(order.status) || !order.approved_at || !order.approved_by) {
    return res.status(403).json({
      error: `Printing strictly blocked: order status is ${order.status}. Owner approval is required.`
    });
  }
  res.json({
    orderId: order.order_id,
    status: order.status,
    approvedBy: order.approved_by,
    downloadUrl: `/api/orders/${encodeURIComponent(order.order_id)}/document`,
    printable: true
  });
});

// Authenticated owner document preview/download (with path traversal defense)
app.get('/api/orders/:orderId/document', requireOwner, async (req, res) => {
  const result = await pool.query(
    `SELECT o.stored_filename, o.document_name, o.mime_type
     FROM print_orders o JOIN shops s ON s.shop_id = o.shop_id
     WHERE s.owner_id = $1 AND o.order_id = $2 LIMIT 1`,
    [req.owner.sub, req.params.orderId]
  );
  if (!result.rows.length) return res.status(404).json({ error: 'Order not found.' });
  const { stored_filename, document_name, mime_type } = result.rows[0];
  const resolved = path.resolve(UPLOAD_DIR, path.basename(stored_filename));
  if (!resolved.startsWith(UPLOAD_DIR + path.sep) || !fs.existsSync(resolved)) {
    return res.status(404).json({ error: 'Document file not found in secure storage.' });
  }
  res.setHeader('Content-Type', mime_type);
  res.setHeader('Content-Disposition', `inline; filename="${sanitizeFileName(document_name)}"`);
  res.setHeader('X-Content-Type-Options', 'nosniff');
  fs.createReadStream(resolved).pipe(res);
});

app.use((err, _req, res, _next) => {
  console.error('Unhandled API error:', err.message);
  res.status(400).json({ error: err.message || 'Bad request.' });
});

app.listen(PORT, () => {
  console.log(`ShyamPrint API running securely on port ${PORT}`);
});
