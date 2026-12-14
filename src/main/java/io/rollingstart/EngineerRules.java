package io.rollingstart;

// 2.0: race engineers, one per car.
//
// New ones start around newSkill (within newSkillSpread) and gain skillGrowth a season up to
// primeAge, then lose skillDecline, varied by skillVariation either way. A former driver starts
// formerDriverStep better for each season raced, up to formerDriverMax.
// A retiring driver becomes an engineer with formerDriverChance; one who stopped longer ago and
// is under returnBefore with returnChance a season.
// When their driver leaves the team, an engineer follows with followChance, plus followStep for
// each season together, if the new team needs one; otherwise they leave with quitChance.
// Teams pick, best first, by skill as they see it (within scoutingError), leaning by loyalty
// toward their own engineer and by formerTeamPull toward someone who raced for them.
// Contracts last 1 to maxContract seasons. Retirement chances rise from firstRetirementAge to
// certain at lastRetirementAge. spareShare of the cars is how many engineers wait for a seat.
// Each season together adds partnershipStep to what a pair achieves, up to partnershipMax.
public record EngineerRules(
        double newSkill,
        double newSkillSpread,
        double skillGrowth,
        double skillDecline,
        double skillVariation,
        int primeAge,
        double formerDriverStep,
        double formerDriverMax,
        double formerDriverChance,
        double returnChance,
        int returnBefore,
        double followChance,
        double followStep,
        double quitChance,
        double scoutingError,
        double loyalty,
        double formerTeamPull,
        int maxContract,
        int firstRetirementAge,
        int lastRetirementAge,
        double spareShare,
        double partnershipStep,
        double partnershipMax) {

    public EngineerRules {
        if(!(newSkill >= 0 && newSkill <= 3 && newSkillSpread >= 0 && skillGrowth >= 0 && skillDecline >= 0 && skillVariation >= 0 && formerDriverStep >= 0 && formerDriverMax >= 0
                && scoutingError >= 0 && loyalty >= 0 && formerTeamPull >= 0 && spareShare >= 0 && partnershipStep >= 0 && partnershipMax >= 0))
            throw new IllegalArgumentException("Engineer values must not be negative");
        for(double chance : new double[]{formerDriverChance, returnChance, followChance, followStep, quitChance})
            if(!(chance >= 0 && chance <= 1))
                throw new IllegalArgumentException("Engineer chances must be from 0 to 1");
        if(maxContract < 1 || firstRetirementAge < 40 || lastRetirementAge <= firstRetirementAge)
            throw new IllegalArgumentException("Engineer contracts and ages are out of range");
    }

    public static EngineerRules defaults(){
        return new EngineerRules(0.9, 0.6, 0.03, 0.02, 0.08, 50, 0.02, 0.3, 0.1, 0.003, 60, 0.5, 0.05, 0.1, 0.3, 0.3, 0.3, 4, 60, 70, 0.1, 0.05, 0.3);
    }

    // What seasons together (this one included) add to a pair's skill
    public double partnershipBonus(int seasonsTogether){
        return Math.min(partnershipMax, partnershipStep * Math.max(0, seasonsTogether - 1));
    }
}
