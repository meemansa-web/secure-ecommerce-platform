-- Stage D V3 Production Query Indexes
-- Adds secondary indexes for common filter/sort paths not covered by unique/FK constraints.

CREATE INDEX idx_vendors_status ON vendors (status);
CREATE INDEX idx_products_active ON products (active);
CREATE INDEX idx_orders_created_at ON orders (created_at);
