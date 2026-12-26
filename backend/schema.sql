-- ShyamPrint PostgreSQL Schema
-- Enforces strict role-based owner approval workflow

CREATE TABLE IF NOT EXISTS owners (
    id UUID PRIMARY KEY,
    name TEXT NOT NULL,
    email TEXT UNIQUE NOT NULL,
    password_hash TEXT NOT NULL,
    role TEXT NOT NULL DEFAULT 'OWNER' CHECK (role = 'OWNER'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS shops (
    shop_id TEXT PRIMARY KEY,
    owner_id UUID NOT NULL REFERENCES owners(id) ON DELETE CASCADE,
    name TEXT NOT NULL,
    address TEXT NOT NULL DEFAULT '',
    phone TEXT NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS print_orders (
    order_id TEXT PRIMARY KEY,
    shop_id TEXT NOT NULL REFERENCES shops(shop_id) ON DELETE CASCADE,
    customer_name TEXT NOT NULL,
    customer_phone TEXT NOT NULL,
    document_name TEXT NOT NULL,
    stored_filename TEXT NOT NULL,
    mime_type TEXT NOT NULL CHECK (mime_type IN ('application/pdf', 'image/jpeg', 'image/png')),
    file_size_bytes BIGINT NOT NULL CHECK (file_size_bytes > 0 AND file_size_bytes <= 26214400),
    file_sha256 TEXT NOT NULL,
    total_document_pages INTEGER NOT NULL DEFAULT 1 CHECK (total_document_pages >= 1),
    copies INTEGER NOT NULL DEFAULT 1 CHECK (copies BETWEEN 1 AND 50),
    quantity INTEGER NOT NULL DEFAULT 1 CHECK (quantity BETWEEN 1 AND 50),
    page_selection_mode TEXT NOT NULL CHECK (page_selection_mode IN ('ALL', 'ODD', 'EVEN', 'CUSTOM')),
    custom_page_range TEXT NOT NULL DEFAULT '',
    color_mode TEXT NOT NULL CHECK (color_mode IN ('BW', 'COLOR')),
    paper_size TEXT NOT NULL CHECK (paper_size IN ('A4', 'A3', 'LETTER', 'LEGAL')),
    duplex_mode TEXT NOT NULL CHECK (duplex_mode IN ('SINGLE', 'DOUBLE')),
    orientation TEXT NOT NULL CHECK (orientation IN ('PORTRAIT', 'LANDSCAPE')),
    special_instructions TEXT NOT NULL DEFAULT '',
    estimated_amount NUMERIC(10, 2) NOT NULL CHECK (estimated_amount >= 0),
    status TEXT NOT NULL DEFAULT 'PENDING_APPROVAL'
        CHECK (status IN ('PENDING_APPROVAL', 'APPROVED', 'REJECTED', 'PRINTING', 'COMPLETED')),
    rejection_reason TEXT NOT NULL DEFAULT '',
    approved_by TEXT NOT NULL DEFAULT '',
    approved_at TIMESTAMPTZ,
    printed_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_orders_shop_status ON print_orders (shop_id, status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_orders_created_at ON print_orders (created_at DESC);

CREATE TABLE IF NOT EXISTS audit_logs (
    id BIGSERIAL PRIMARY KEY,
    order_id TEXT REFERENCES print_orders(order_id) ON DELETE CASCADE,
    action TEXT NOT NULL,
    actor TEXT NOT NULL,
    details TEXT NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
