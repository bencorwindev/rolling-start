package io.rollingstart;

// 2.0: money an owner put into their organization (positive) or took out (negative) after a season
public record OwnerTransfer(int season, long organizationId, long ownerId, long amount) {
    public OwnerTransfer {
        if(amount == 0)
            throw new IllegalArgumentException("A transfer needs an amount");
    }
}
