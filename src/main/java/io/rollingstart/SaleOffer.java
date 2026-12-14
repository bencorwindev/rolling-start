package io.rollingstart;

// 2.0, Organization mode: what somebody offers for the player's organization in the offseason
// before `season`; price is null when the player looked for a buyer and nobody came.
// unasked: they came by themselves
public record SaleOffer(int season, long organizationId, Long price, boolean unasked) {
    public SaleOffer {
        if(price != null && price < 0)
            throw new IllegalArgumentException("A price must not be negative");
    }
}
