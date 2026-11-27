package io.rollingstart;

// Contract lengths offered to drivers from fromAge until the next band's fromAge
public record LengthBand(int fromAge, int minSeasons, int maxSeasons) {
    public LengthBand {
        if(fromAge < 0 || minSeasons < 1 || maxSeasons < minSeasons)
            throw new IllegalArgumentException("Length bands need a non-negative age and 1 <= minimum <= maximum seasons");
    }
}
