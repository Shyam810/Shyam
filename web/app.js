(() => {
  'use strict';

  const API_BASE = (window.SHYAMPRINT_CONFIG?.API_BASE_URL || window.location.origin).replace(/\/+$/, '');
  const params = new URLSearchParams(window.location.search);
  const shopId = (params.get('shop') || 'SP-SHOP-001').trim();

  const state = {
    selectedFile: null,
    previewObjectUrl: null,
    pricing: { bwPerPage: 2, colorPerPage: 10, duplexDiscountPercent: 10 },
    pollTimer: null
  };

  const el = (id) => document.getElementById(id);

  async function loadShopInfo() {
    el('shopBadge').textContent = `Shop: ${shopId}`;
    try {
      const res = await fetch(`${API_BASE}/api/public/shops/${encodeURIComponent(shopId)}`);
      if (!res.ok) throw new Error('Shop not found');
      const data = await res.json();
      el('shopSubtitle').textContent = data.name || 'QR Print Shop';
      if (data.pricing) state.pricing = data.pricing;
      updateEstimate();
    } catch {
      el('shopSubtitle').textContent = `Shop ID ${shopId} (connect API URL to sync)`;
    }
  }

  function formatBytes(bytes) {
    if (bytes < 1024) return `${bytes} B`;
    if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
    return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
  }

  function showError(msg) {
    const box = el('formError');
    box.textContent = msg;
    box.classList.remove('hidden');
  }

  function clearError() {
    const box = el('formError');
    box.textContent = '';
    box.classList.add('hidden');
  }

  function handleFileSelected(file) {
    clearError();
    if (!file) return;
    const allowed = new Set(['application/pdf', 'image/jpeg', 'image/png']);
    if (!allowed.has(file.type)) {
      showError('Only PDF, JPG, and PNG files are allowed.');
      return;
    }
    if (file.size > 25 * 1024 * 1024) {
      showError('File exceeds the 25 MB limit.');
      return;
    }

    if (state.previewObjectUrl) URL.revokeObjectURL(state.previewObjectUrl);
    state.selectedFile = file;
    state.previewObjectUrl = URL.createObjectURL(file);

    el('dropTitle').textContent = `Selected: ${file.name}`;
    el('fileNameLabel').textContent = file.name;
    el('fileSizeLabel').textContent = formatBytes(file.size);
    el('previewContainer').classList.remove('hidden');

    const imgEl = el('imagePreview');
    const pdfEl = el('pdfPreview');
    if (file.type === 'application/pdf') {
      imgEl.classList.add('hidden');
      pdfEl.data = state.previewObjectUrl;
      pdfEl.classList.remove('hidden');
    } else {
      pdfEl.classList.add('hidden');
      imgEl.src = state.previewObjectUrl;
      imgEl.classList.remove('hidden');
    }
    updateEstimate();
  }

  function estimateSelectedPagesFallback() {
    const mode = el('pageSelectionMode').value;
    if (mode === 'CUSTOM') {
      const raw = el('customPageRange').value.trim();
      if (!raw) return 1;
      const pages = new Set();
      raw.split(',').forEach((part) => {
        const token = part.trim();
        if (token.includes('-')) {
          const [a, b] = token.split('-').map((n) => parseInt(n.trim(), 10));
          if (Number.isFinite(a) && Number.isFinite(b) && a > 0 && b >= a) {
            for (let p = a; p <= Math.min(b, a + 200); p++) pages.add(p);
          }
        } else {
          const p = parseInt(token, 10);
          if (Number.isFinite(p) && p > 0) pages.add(p);
        }
      });
      return Math.max(1, pages.size);
    }
    return 1;
  }

  function updateEstimate() {
    const copies = Math.min(50, Math.max(1, parseInt(el('copiesInput').value, 10) || 1));
    const quantity = Math.min(50, Math.max(1, parseInt(el('quantityInput').value, 10) || 1));
    const paperSize = el('paperSize').value;
    const colorMode = el('colorMode').value;
    const duplexMode = el('duplexMode').value;
    const estPages = estimateSelectedPagesFallback();

    const baseRate = colorMode === 'COLOR' ? state.pricing.colorPerPage : state.pricing.bwPerPage;
    const multiplier = paperSize === 'A3' ? 2 : paperSize === 'LEGAL' ? 1.25 : 1;
    let total = estPages * copies * quantity * baseRate * multiplier;
    if (duplexMode === 'DOUBLE' && estPages > 1) {
      total *= 1 - state.pricing.duplexDiscountPercent / 100;
    }
    el('estimateAmount').textContent = `₹${(Math.ceil(total * 100) / 100).toFixed(2)}`;
    el('estimateFormula').textContent =
      `Exact total verified by server after counting PDF pages (${copies}×${quantity}, ${colorMode === 'COLOR' ? 'Colour' : 'B&W'}, ${paperSize})`;
  }

  function renderStatusBadge(status) {
    const badge = el('confirmedStatusBadge');
    badge.className = 'status-pill';
    const map = {
      PENDING_APPROVAL: ['pending', 'Pending Approval'],
      APPROVED: ['approved', 'Approved — Ready to Print'],
      PRINTING: ['printing', 'Printing'],
      COMPLETED: ['completed', 'Completed'],
      REJECTED: ['rejected', 'Rejected']
    };
    const [cls, label] = map[status] || ['pending', status];
    badge.classList.add(cls);
    badge.textContent = label;
  }

  function startOrderStatusPolling(orderId) {
    if (state.pollTimer) clearInterval(state.pollTimer);
    state.pollTimer = setInterval(async () => {
      try {
        const res = await fetch(`${API_BASE}/api/public/orders/${encodeURIComponent(orderId)}/status`);
        if (!res.ok) return;
        const data = await res.json();
        renderStatusBadge(data.status);
        if (data.status === 'COMPLETED' || data.status === 'REJECTED') {
          clearInterval(state.pollTimer);
        }
      } catch {
        // Retry silently on next tick
      }
    }, 8000);
  }

  // Event wiring
  const dropZone = el('dropZone');
  const fileInput = el('fileInput');
  dropZone.addEventListener('click', () => fileInput.click());
  dropZone.addEventListener('keydown', (e) => {
    if (e.key === 'Enter' || e.key === ' ') {
      e.preventDefault();
      fileInput.click();
    }
  });
  dropZone.addEventListener('dragover', (e) => {
    e.preventDefault();
    dropZone.classList.add('dragover');
  });
  dropZone.addEventListener('dragleave', () => dropZone.classList.remove('dragover'));
  dropZone.addEventListener('drop', (e) => {
    e.preventDefault();
    dropZone.classList.remove('dragover');
    if (e.dataTransfer?.files?.length) handleFileSelected(e.dataTransfer.files[0]);
  });
  fileInput.addEventListener('change', (e) => {
    if (e.target.files?.length) handleFileSelected(e.target.files[0]);
  });

  el('pageSelectionMode').addEventListener('change', () => {
    const isCustom = el('pageSelectionMode').value === 'CUSTOM';
    el('customRangeWrapper').classList.toggle('hidden', !isCustom);
    updateEstimate();
  });

  ['copiesInput', 'quantityInput', 'paperSize', 'colorMode', 'duplexMode', 'customPageRange'].forEach((id) => {
    el(id).addEventListener('input', updateEstimate);
    el(id).addEventListener('change', updateEstimate);
  });

  el('printOrderForm').addEventListener('submit', async (e) => {
    e.preventDefault();
    clearError();

    const name = el('customerName').value.trim();
    const phone = el('customerPhone').value.trim();
    if (name.length < 2) return showError('Please enter your full name.');
    if (phone.replace(/\D/g, '').length < 7) return showError('Please enter a valid mobile number.');
    if (!state.selectedFile) return showError('Please upload a PDF, JPG, or PNG document.');

    const submitBtn = el('submitBtn');
    submitBtn.disabled = true;
    submitBtn.textContent = 'Uploading securely…';

    try {
      const formData = new FormData();
      formData.append('file', state.selectedFile);
      formData.append('shopId', shopId);
      formData.append('customerName', name);
      formData.append('customerPhone', phone);
      formData.append('copies', el('copiesInput').value);
      formData.append('quantity', el('quantityInput').value);
      formData.append('pageSelectionMode', el('pageSelectionMode').value);
      formData.append('customPageRange', el('customPageRange').value.trim());
      formData.append('colorMode', el('colorMode').value);
      formData.append('paperSize', el('paperSize').value);
      formData.append('duplexMode', el('duplexMode').value);
      formData.append('orientation', el('orientation').value);
      formData.append('specialInstructions', el('specialInstructions').value.trim());

      const res = await fetch(`${API_BASE}/api/orders`, { method: 'POST', body: formData });
      const data = await res.json();
      if (!res.ok) throw new Error(data.error || 'Could not submit order.');

      el('orderFormSection').classList.add('hidden');
      el('confirmationSection').classList.remove('hidden');
      el('confirmedOrderId').textContent = data.orderId;
      el('confirmedAmount').textContent = `₹${Number(data.estimatedAmount).toFixed(2)}`;
      renderStatusBadge(data.status);
      startOrderStatusPolling(data.orderId);
    } catch (err) {
      showError(err.message || 'Upload failed. Please check the backend connection.');
    } finally {
      submitBtn.disabled = false;
      submitBtn.textContent = 'Submit Print Order for Approval';
    }
  });

  el('newOrderBtn').addEventListener('click', () => {
    if (state.pollTimer) clearInterval(state.pollTimer);
    el('printOrderForm').reset();
    state.selectedFile = null;
    el('dropTitle').textContent = 'Tap to choose or drag & drop';
    el('previewContainer').classList.add('hidden');
    el('customRangeWrapper').classList.add('hidden');
    el('confirmationSection').classList.add('hidden');
    el('orderFormSection').classList.remove('hidden');
    updateEstimate();
  });

  loadShopInfo();
})();
