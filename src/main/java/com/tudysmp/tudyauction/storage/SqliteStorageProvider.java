package com.tudysmp.tudyauction.storage;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class SqliteStorageProvider implements StorageProvider {

    private final SqliteDatabase database;

    public SqliteStorageProvider(SqliteDatabase database) {
        this.database = database;
    }

    @Override
    public CompletableFuture<Void> init() {
        return database.run(conn -> {
            try (Statement st = conn.createStatement()) {
                st.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS tudyauction_listings (
                            id          INTEGER PRIMARY KEY AUTOINCREMENT,
                            seller_uuid TEXT NOT NULL,
                            seller_name TEXT NOT NULL,
                            item_bytes  BLOB NOT NULL,
                            item_name   TEXT NOT NULL,
                            material    TEXT NOT NULL,
                            amount      INTEGER NOT NULL,
                            price       REAL NOT NULL,
                            created_at  INTEGER NOT NULL
                        )""");
                st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_tudyauction_seller ON tudyauction_listings(seller_uuid)");
                st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_tudyauction_price ON tudyauction_listings(price)");

                st.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS tudyauction_claims (
                            id          INTEGER PRIMARY KEY AUTOINCREMENT,
                            player_uuid TEXT NOT NULL,
                            item_bytes  BLOB NOT NULL,
                            created_at  INTEGER NOT NULL
                        )""");
                st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_tudyauction_claims_player ON tudyauction_claims(player_uuid)");

                st.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS tudyauction_history (
                            id           INTEGER PRIMARY KEY AUTOINCREMENT,
                            buyer_uuid   TEXT NOT NULL,
                            buyer_name   TEXT NOT NULL,
                            seller_name  TEXT NOT NULL,
                            item_bytes   BLOB NOT NULL,
                            item_name    TEXT NOT NULL,
                            amount       INTEGER NOT NULL,
                            price        REAL NOT NULL,
                            purchased_at INTEGER NOT NULL
                        )""");
                st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_tudyauction_history_buyer ON tudyauction_history(buyer_uuid, purchased_at DESC)");
            }
        });
    }

    @Override
    public CompletableFuture<List<Listing>> loadListings() {
        return database.supply(conn -> {
            List<Listing> list = new ArrayList<>();
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery("SELECT id, seller_uuid, seller_name, item_bytes, item_name, material, amount, price, created_at FROM tudyauction_listings")) {
                while (rs.next()) {
                    try {
                        list.add(new Listing(
                                rs.getLong("id"),
                                UUID.fromString(rs.getString("seller_uuid")),
                                rs.getString("seller_name"),
                                rs.getBytes("item_bytes"),
                                rs.getString("item_name"),
                                rs.getString("material"),
                                rs.getInt("amount"),
                                rs.getDouble("price"),
                                rs.getLong("created_at")
                        ));
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
            return list;
        });
    }

    @Override
    public CompletableFuture<Long> insertListing(Listing listing) {
        return database.supply(conn -> {
            String sql = """
                    INSERT INTO tudyauction_listings (seller_uuid, seller_name, item_bytes, item_name, material, amount, price, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)""";
            try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, listing.sellerId().toString());
                ps.setString(2, listing.sellerName());
                ps.setBytes(3, listing.itemBytes());
                ps.setString(4, listing.itemName());
                ps.setString(5, listing.material());
                ps.setInt(6, listing.amount());
                ps.setDouble(7, listing.price());
                ps.setLong(8, listing.createdAt());
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    return keys.next() ? keys.getLong(1) : -1L;
                }
            }
        });
    }

    @Override
    public CompletableFuture<Void> deleteListing(long id) {
        return database.run(conn -> {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM tudyauction_listings WHERE id = ?")) {
                ps.setLong(1, id);
                ps.executeUpdate();
            }
        });
    }

    @Override
    public CompletableFuture<List<ClaimItem>> loadClaims() {
        return database.supply(conn -> {
            List<ClaimItem> list = new ArrayList<>();
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery("SELECT id, player_uuid, item_bytes, created_at FROM tudyauction_claims")) {
                while (rs.next()) {
                    try {
                        list.add(new ClaimItem(
                                rs.getLong("id"),
                                UUID.fromString(rs.getString("player_uuid")),
                                rs.getBytes("item_bytes"),
                                rs.getLong("created_at")
                        ));
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
            return list;
        });
    }

    @Override
    public CompletableFuture<Long> insertClaim(UUID playerId, byte[] itemBytes, long createdAt) {
        return database.supply(conn -> {
            String sql = "INSERT INTO tudyauction_claims (player_uuid, item_bytes, created_at) VALUES (?, ?, ?)";
            try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, playerId.toString());
                ps.setBytes(2, itemBytes);
                ps.setLong(3, createdAt);
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    return keys.next() ? keys.getLong(1) : -1L;
                }
            }
        });
    }

    @Override
    public CompletableFuture<Void> deleteClaim(long id) {
        return database.run(conn -> {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM tudyauction_claims WHERE id = ?")) {
                ps.setLong(1, id);
                ps.executeUpdate();
            }
        });
    }

    @Override
    public CompletableFuture<List<PurchaseRecord>> loadHistory() {
        return database.supply(conn -> {
            List<PurchaseRecord> list = new ArrayList<>();
            String sql = "SELECT id, buyer_uuid, buyer_name, seller_name, item_bytes, item_name, amount, price, purchased_at FROM tudyauction_history ORDER BY purchased_at DESC";
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(sql)) {
                while (rs.next()) {
                    try {
                        list.add(new PurchaseRecord(
                                rs.getLong("id"),
                                UUID.fromString(rs.getString("buyer_uuid")),
                                rs.getString("buyer_name"),
                                rs.getString("seller_name"),
                                rs.getBytes("item_bytes"),
                                rs.getString("item_name"),
                                rs.getInt("amount"),
                                rs.getDouble("price"),
                                rs.getLong("purchased_at")
                        ));
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
            return list;
        });
    }

    @Override
    public CompletableFuture<Long> insertHistory(PurchaseRecord rec) {
        return database.supply(conn -> {
            String sql = """
                    INSERT INTO tudyauction_history (buyer_uuid, buyer_name, seller_name, item_bytes, item_name, amount, price, purchased_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)""";
            try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, rec.buyerId().toString());
                ps.setString(2, rec.buyerName());
                ps.setString(3, rec.sellerName());
                ps.setBytes(4, rec.itemBytes());
                ps.setString(5, rec.itemName());
                ps.setInt(6, rec.amount());
                ps.setDouble(7, rec.price());
                ps.setLong(8, rec.purchasedAt());
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    return keys.next() ? keys.getLong(1) : -1L;
                }
            }
        });
    }

    @Override
    public void shutdown() {
        database.close();
    }
}
