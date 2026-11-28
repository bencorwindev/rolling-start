package io.rollingstart;

// A name a pyramid, series, team or organization used before being renamed, up to
// and including lastSeason
public record EarlierName(String name, int lastSeason) {
    public EarlierName {
        if(name == null || name.isBlank())
            throw new IllegalArgumentException("Name must not be empty");
    }
}
