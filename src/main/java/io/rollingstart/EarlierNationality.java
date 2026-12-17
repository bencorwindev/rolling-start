package io.rollingstart;

// 2.1: a flag a team raced under before a buyer changed it, up to and including lastSeason
public record EarlierNationality(Nationality nationality, int lastSeason) {
    public EarlierNationality {
        if(nationality == null)
            throw new IllegalArgumentException("Nationality must not be null");
    }
}
