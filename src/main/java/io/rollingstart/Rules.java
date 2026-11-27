package io.rollingstart;

// Every tunable number in the game, grouped by area. Engine code reads these
// instead of hard-coding values. Model constructors check only basic sanity;
// World checks objects against these rules when it creates them, so a rule
// change never stops an old save from loading.
//
// Values still to be designed (the market and finance values) are added as each one is designed.
public record Rules(RaceRules race, TimingRules timing, InjuryRules injuries, ProgressionRules progression, RetirementRules retirement, GenerationRules generation, ContractRules contracts, FinanceRules finance, UniverseRules universe, CareerRules career, MarketRules market, EconomyRules economy, AcademyRules academy, MidSeasonRules midSeason, CarNumberRules carNumbers, HallOfFameRules hallOfFame) {
    public Rules {
        if(race == null || timing == null || injuries == null || progression == null || retirement == null || generation == null || contracts == null || finance == null || universe == null || career == null || market == null || economy == null || academy == null || midSeason == null || carNumbers == null || hallOfFame == null)
            throw new IllegalArgumentException("Every rule group is required");
    }

    // The values from the design document
    public static Rules defaults(){
        return new Rules(RaceRules.defaults(), TimingRules.defaults(), InjuryRules.defaults(), ProgressionRules.defaults(), RetirementRules.defaults(), GenerationRules.defaults(), ContractRules.defaults(), FinanceRules.defaults(), UniverseRules.defaults(), CareerRules.defaults(), MarketRules.defaults(), EconomyRules.defaults(), AcademyRules.defaults(), MidSeasonRules.defaults(), CarNumberRules.defaults(), HallOfFameRules.defaults());
    }
}
