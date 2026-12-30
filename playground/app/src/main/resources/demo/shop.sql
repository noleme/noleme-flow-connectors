-- The database of a made-up shop. The playground has it in an SQLite in memory, and the PostgreSQL of compose.yaml runs this the first time that it starts.

-- Prices and amounts are in cents
create table products (sku text primary key, name text not null, price integer not null, former_price integer, updated_at timestamptz);
create table orders (id text primary key, customer text not null, amount integer not null, currency text not null, at timestamptz not null);

-- What the shop leaves there for others, in the same transaction as what it writes
create table outbox (id integer primary key generated always as identity, event text not null, sku text not null, price integer not null, at timestamptz not null, sent_at timestamptz);

-- For the samples that read open data
create table earthquakes (id text primary key, at timestamptz, place text, magnitude double precision, depth double precision, latitude double precision, longitude double precision);
create table datasets (link text primary key, title text, publisher text, published text);

insert into products (sku, name, price) values
    ('SKU-100', 'Hammer', 1000),
    ('SKU-101', 'Saw', 1350),
    ('SKU-102', 'Drill', 1700),
    ('SKU-103', 'Lamp', 2050),
    ('SKU-104', 'Rake', 2400),
    ('SKU-105', 'Shovel', 2750),
    ('SKU-106', 'Ladder', 3100),
    ('SKU-107', 'Bucket', 3450),
    ('SKU-108', 'Brush', 3800),
    ('SKU-109', 'Wrench', 4150);

insert into outbox (event, sku, price, at) values
    ('created', 'SKU-100', 770, '2026-12-26T09:00:00Z'),
    ('created', 'SKU-107', 3230, '2026-12-26T09:10:00Z'),
    ('created', 'SKU-104', 2190, '2026-12-26T09:20:00Z'),
    ('created', 'SKU-101', 1150, '2026-12-26T09:30:00Z'),
    ('created', 'SKU-108', 3610, '2026-12-26T09:40:00Z'),
    ('created', 'SKU-105', 2570, '2026-12-26T09:50:00Z'),
    ('created', 'SKU-102', 1530, '2026-12-26T10:00:00Z'),
    ('created', 'SKU-109', 3990, '2026-12-26T10:10:00Z'),
    ('created', 'SKU-106', 2950, '2026-12-26T10:20:00Z'),
    ('created', 'SKU-103', 1910, '2026-12-26T10:30:00Z'),
    ('price-changed', 'SKU-100', 870, '2026-12-26T10:40:00Z'),
    ('price-changed', 'SKU-107', 3330, '2026-12-26T10:50:00Z'),
    ('price-changed', 'SKU-104', 2290, '2026-12-26T11:00:00Z'),
    ('price-changed', 'SKU-101', 1250, '2026-12-26T11:10:00Z'),
    ('price-changed', 'SKU-108', 3710, '2026-12-26T11:20:00Z'),
    ('price-changed', 'SKU-105', 2670, '2026-12-26T11:30:00Z'),
    ('price-changed', 'SKU-102', 1630, '2026-12-26T11:40:00Z'),
    ('price-changed', 'SKU-109', 4090, '2026-12-26T11:50:00Z'),
    ('price-changed', 'SKU-106', 3050, '2026-12-26T12:00:00Z'),
    ('price-changed', 'SKU-103', 2010, '2026-12-26T12:10:00Z'),
    ('price-changed', 'SKU-100', 970, '2026-12-26T12:20:00Z'),
    ('price-changed', 'SKU-107', 3430, '2026-12-26T12:30:00Z'),
    ('price-changed', 'SKU-104', 2390, '2026-12-26T12:40:00Z'),
    ('price-changed', 'SKU-101', 1350, '2026-12-26T12:50:00Z');
