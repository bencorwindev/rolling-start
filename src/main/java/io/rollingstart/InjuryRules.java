package io.rollingstart;

// Injuries and illness, rolled for every active driver before each round. An
// absence lasts one round, then has the continue chance of lasting one more,
// again and again, so most are short and a few run long (into next season, too).
public record InjuryRules(double injuryChance, double illnessChance, double injuryContinueChance, double illnessContinueChance) {
    public InjuryRules {
        if(!(injuryChance >= 0 && injuryChance <= 1) || !(illnessChance >= 0 && illnessChance <= 1))
            throw new IllegalArgumentException("Injury and illness chances must be between 0 and 1");
        if(!(injuryContinueChance >= 0 && injuryContinueChance < 1) || !(illnessContinueChance >= 0 && illnessContinueChance < 1))
            throw new IllegalArgumentException("Continue chances must be from 0 to below 1");
    }

    // 0.5% injury and 0.5% illness per driver per round; injuries continue 50% of the time, illness 20%
    public static InjuryRules defaults(){
        return new InjuryRules(0.005, 0.005, 0.5, 0.2);
    }
}
