-- ============================================================================
-- V1: Initial OrderFlow Schema (Microsoft SQL Server)
-- ============================================================================

-- 1. Categories
CREATE TABLE dbo.categories (
    id          BIGINT IDENTITY(1,1) NOT NULL,
    name        NVARCHAR(100)        NOT NULL,
    description NVARCHAR(500)        NULL,
    created_at  DATETIME2            NOT NULL CONSTRAINT DF_categories_created_at DEFAULT (SYSUTCDATETIME()),

    CONSTRAINT PK_categories PRIMARY KEY CLUSTERED (id),
    CONSTRAINT UQ_categories_name UNIQUE (name)
);
GO

-- 2. Products
CREATE TABLE dbo.products (
    id             BIGINT IDENTITY(1,1) NOT NULL,
    sku            NVARCHAR(50)         NOT NULL,
    name           NVARCHAR(150)        NOT NULL,
    description    NVARCHAR(1000)       NULL,
    price          DECIMAL(18, 2)       NOT NULL,
    stock_quantity INT                  NOT NULL CONSTRAINT DF_products_stock DEFAULT (0),
    category_id    BIGINT               NOT NULL,
    created_at     DATETIME2            NOT NULL CONSTRAINT DF_products_created_at DEFAULT (SYSUTCDATETIME()),
    updated_at     DATETIME2            NOT NULL CONSTRAINT DF_products_updated_at DEFAULT (SYSUTCDATETIME()),

    CONSTRAINT PK_products PRIMARY KEY CLUSTERED (id),
    CONSTRAINT UQ_products_sku UNIQUE (sku),
    CONSTRAINT FK_products_category FOREIGN KEY (category_id) REFERENCES dbo.categories (id),
    CONSTRAINT CK_products_price_non_negative CHECK (price >= 0),
    CONSTRAINT CK_products_stock_non_negative CHECK (stock_quantity >= 0)
);
GO

-- 3. Customers
CREATE TABLE dbo.customers (
    id         BIGINT IDENTITY(1,1) NOT NULL,
    full_name  NVARCHAR(150)        NOT NULL,
    email      NVARCHAR(255)        NOT NULL,
    phone      NVARCHAR(30)         NULL,
    created_at DATETIME2            NOT NULL CONSTRAINT DF_customers_created_at DEFAULT (SYSUTCDATETIME()),

    CONSTRAINT PK_customers PRIMARY KEY CLUSTERED (id),
    CONSTRAINT UQ_customers_email UNIQUE (email)
);
GO

-- 4. Orders
CREATE TABLE dbo.orders (
    id           BIGINT IDENTITY(1,1) NOT NULL,
    customer_id  BIGINT               NOT NULL,
    status       NVARCHAR(30)         NOT NULL CONSTRAINT DF_orders_status DEFAULT ('PENDING'),
    total_amount DECIMAL(18, 2)       NOT NULL CONSTRAINT DF_orders_total_amount DEFAULT (0.00),
    created_at   DATETIME2            NOT NULL CONSTRAINT DF_orders_created_at DEFAULT (SYSUTCDATETIME()),
    updated_at   DATETIME2            NOT NULL CONSTRAINT DF_orders_updated_at DEFAULT (SYSUTCDATETIME()),

    CONSTRAINT PK_orders PRIMARY KEY CLUSTERED (id),
    CONSTRAINT FK_orders_customer FOREIGN KEY (customer_id) REFERENCES dbo.customers (id),
    CONSTRAINT CK_orders_status CHECK (status IN ('PENDING', 'CONFIRMED', 'SHIPPED', 'DELIVERED', 'CANCELLED')),
    CONSTRAINT CK_orders_total_non_negative CHECK (total_amount >= 0)
);
GO

-- 5. Order Items (Join table with price snapshot)
CREATE TABLE dbo.order_items (
    id         BIGINT IDENTITY(1,1) NOT NULL,
    order_id   BIGINT               NOT NULL,
    product_id BIGINT               NOT NULL,
    quantity   INT                  NOT NULL,
    unit_price DECIMAL(18, 2)       NOT NULL,

    CONSTRAINT PK_order_items PRIMARY KEY CLUSTERED (id),
    CONSTRAINT FK_order_items_order FOREIGN KEY (order_id) REFERENCES dbo.orders (id) ON DELETE CASCADE,
    CONSTRAINT FK_order_items_product FOREIGN KEY (product_id) REFERENCES dbo.products (id),
    CONSTRAINT UQ_order_items_order_product UNIQUE (order_id, product_id),
    CONSTRAINT CK_order_items_quantity_positive CHECK (quantity > 0),
    CONSTRAINT CK_order_items_unit_price_non_negative CHECK (unit_price >= 0)
);
GO

-- ============================================================================
-- Non-Clustered Indexes on Foreign Keys & Frequent Filter Columns
-- ============================================================================
CREATE INDEX IX_products_category_id   ON dbo.products (category_id);
CREATE INDEX IX_orders_customer_id     ON dbo.orders (customer_id);
CREATE INDEX IX_orders_status          ON dbo.orders (status);
CREATE INDEX IX_order_items_order_id   ON dbo.order_items (order_id);
CREATE INDEX IX_order_items_product_id ON dbo.order_items (product_id);
GO
