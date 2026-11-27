package io.rollingstart;

// A defending tier-1 champion takes number 1 for their title defence with this chance.
public record CarNumberRules(double numberOneChance) {
    public CarNumberRules {
        if(!(numberOneChance >= 0 && numberOneChance <= 1))
            throw new IllegalArgumentException("Number one chance must be between 0 and 1");
    }

    public static CarNumberRules defaults(){
        return new CarNumberRules(0.5);
    }
}
