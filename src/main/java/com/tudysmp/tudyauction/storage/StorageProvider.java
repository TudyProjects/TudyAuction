package com.tudysmp.tudyauction.storage;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public interface StorageProvider {

    record Listing(
            long id,
            UUID sellerId,
            String sellerName,
            byte[] itemBytes,
            String itemName,
            String material,
            int amount,
            double price,
            long createdAt
    ) {}

    record ClaimItem(long id, UUID playerId, byte[] itemBytes, long createdAt) {}

    record PurchaseRecord(
            long id,
            UUID buyerId,
            String buyerName,
            String sellerName,
            byte[] itemBytes,
            String itemName,
            int amount,
            double price,
            long purchasedAt
    ) {}

    CompletableFuture<Void> init();

    CompletableFuture<List<Listing>> loadListings();

    CompletableFuture<Long> insertListing(Listing listing);

    CompletableFuture<Void> deleteListing(long id);

    CompletableFuture<List<ClaimItem>> loadClaims();

    CompletableFuture<Long> insertClaim(UUID playerId, byte[] itemBytes, long createdAt);

    CompletableFuture<Void> deleteClaim(long id);

    CompletableFuture<List<PurchaseRecord>> loadHistory();

    CompletableFuture<Long> insertHistory(PurchaseRecord record);

    void shutdown();
}
