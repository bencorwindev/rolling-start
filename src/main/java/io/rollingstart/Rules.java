package io.rollingstart;

// Every tunable number in the game, grouped by area. Engine code reads these
// instead of hard-coding values. Model constructors check only basic sanity;
// World checks objects against these rules when it creates them, so a rule
// change never stops an old save from loading.
//
// Values still to be designed (the market and finance values) are added as each one is designed.
public record Rules(RaceRules race, TimingRules timing, InjuryRules injuries, ProgressionRules progression, RetirementRules retirement, GenerationRules generation, ContractRules contracts, FinanceRules finance, UniverseRules universe, CareerRules career, MarketRules market, EconomyRules economy, AcademyRules academy, MidSeasonRules midSeason, CarNumberRules carNumbers, HallOfFameRules hallOfFame, CarRules car, PitRules pit, EngineerRules engineers, EventRules events, OwnerRules owners, OfferRules offers, TransferRules transfers, SpendingRules spending, VoteRules votes, LegacyRules legacy, TeamSaleRules teamSales) {
    public Rules {
        if(teamSales == null)
            teamSales = TeamSaleRules.defaults();   // careers from before 2.1 have none
        if(legacy == null)
            legacy = LegacyRules.defaults();   // as below
        if(votes == null)
            votes = VoteRules.defaults();   // as below
        if(spending == null)
            spending = SpendingRules.defaults();   // as below
        if(transfers == null)
            transfers = TransferRules.defaults();   // as below
        if(offers == null)
            offers = OfferRules.defaults();   // as below
        if(owners == null)
            owners = OwnerRules.defaults();   // early 2.0 test careers have none
        if(race == null || timing == null || injuries == null || progression == null || retirement == null || generation == null || contracts == null || finance == null || universe == null || career == null || market == null || economy == null || academy == null || midSeason == null || carNumbers == null || hallOfFame == null || car == null || pit == null || engineers == null || events == null)
            throw new IllegalArgumentException("Every rule group is required");
    }

    public Rules with(OfferRules offers){
        return new Rules(race, timing, injuries, progression, retirement, generation, contracts, finance, universe, career, market, economy, academy, midSeason, carNumbers, hallOfFame, car, pit, engineers, events, owners, offers, transfers, spending, votes, legacy, teamSales);
    }

    public Rules with(TransferRules transfers){
        return new Rules(race, timing, injuries, progression, retirement, generation, contracts, finance, universe, career, market, economy, academy, midSeason, carNumbers, hallOfFame, car, pit, engineers, events, owners, offers, transfers, spending, votes, legacy, teamSales);
    }

    public Rules with(SpendingRules spending){
        return new Rules(race, timing, injuries, progression, retirement, generation, contracts, finance, universe, career, market, economy, academy, midSeason, carNumbers, hallOfFame, car, pit, engineers, events, owners, offers, transfers, spending, votes, legacy, teamSales);
    }

    public Rules with(VoteRules votes){
        return new Rules(race, timing, injuries, progression, retirement, generation, contracts, finance, universe, career, market, economy, academy, midSeason, carNumbers, hallOfFame, car, pit, engineers, events, owners, offers, transfers, spending, votes, legacy, teamSales);
    }

    public Rules with(LegacyRules legacy){
        return new Rules(race, timing, injuries, progression, retirement, generation, contracts, finance, universe, career, market, economy, academy, midSeason, carNumbers, hallOfFame, car, pit, engineers, events, owners, offers, transfers, spending, votes, legacy, teamSales);
    }

    public Rules with(TeamSaleRules teamSales){
        return new Rules(race, timing, injuries, progression, retirement, generation, contracts, finance, universe, career, market, economy, academy, midSeason, carNumbers, hallOfFame, car, pit, engineers, events, owners, offers, transfers, spending, votes, legacy, teamSales);
    }

    // The values from the design document
    public static Rules defaults(){
        return new Rules(RaceRules.defaults(), TimingRules.defaults(), InjuryRules.defaults(), ProgressionRules.defaults(), RetirementRules.defaults(), GenerationRules.defaults(), ContractRules.defaults(), FinanceRules.defaults(), UniverseRules.defaults(), CareerRules.defaults(), MarketRules.defaults(), EconomyRules.defaults(), AcademyRules.defaults(), MidSeasonRules.defaults(), CarNumberRules.defaults(), HallOfFameRules.defaults(), CarRules.defaults(), PitRules.defaults(), EngineerRules.defaults(), EventRules.defaults(), OwnerRules.defaults(), OfferRules.defaults(), TransferRules.defaults(), SpendingRules.defaults(), VoteRules.defaults(), LegacyRules.defaults(), TeamSaleRules.defaults());
    }

    public Rules(RaceRules race, TimingRules timing, InjuryRules injuries, ProgressionRules progression, RetirementRules retirement, GenerationRules generation, ContractRules contracts, FinanceRules finance, UniverseRules universe, CareerRules career, MarketRules market, EconomyRules economy, AcademyRules academy, MidSeasonRules midSeason, CarNumberRules carNumbers, HallOfFameRules hallOfFame, CarRules car, PitRules pit, EngineerRules engineers, EventRules events, OwnerRules owners, OfferRules offers){
        this(race, timing, injuries, progression, retirement, generation, contracts, finance, universe, career, market, economy, academy, midSeason, carNumbers, hallOfFame, car, pit, engineers, events, owners, offers, TransferRules.defaults(), SpendingRules.defaults(), VoteRules.defaults(), LegacyRules.defaults(), TeamSaleRules.defaults());
    }

    public Rules(RaceRules race, TimingRules timing, InjuryRules injuries, ProgressionRules progression, RetirementRules retirement, GenerationRules generation, ContractRules contracts, FinanceRules finance, UniverseRules universe, CareerRules career, MarketRules market, EconomyRules economy, AcademyRules academy, MidSeasonRules midSeason, CarNumberRules carNumbers, HallOfFameRules hallOfFame, CarRules car, PitRules pit, EngineerRules engineers, EventRules events, OwnerRules owners){
        this(race, timing, injuries, progression, retirement, generation, contracts, finance, universe, career, market, economy, academy, midSeason, carNumbers, hallOfFame, car, pit, engineers, events, owners, OfferRules.defaults(), TransferRules.defaults(), SpendingRules.defaults(), VoteRules.defaults(), LegacyRules.defaults(), TeamSaleRules.defaults());
    }

    public Rules(RaceRules race, TimingRules timing, InjuryRules injuries, ProgressionRules progression, RetirementRules retirement, GenerationRules generation, ContractRules contracts, FinanceRules finance, UniverseRules universe, CareerRules career, MarketRules market, EconomyRules economy, AcademyRules academy, MidSeasonRules midSeason, CarNumberRules carNumbers, HallOfFameRules hallOfFame, CarRules car, PitRules pit, EngineerRules engineers, EventRules events){
        this(race, timing, injuries, progression, retirement, generation, contracts, finance, universe, career, market, economy, academy, midSeason, carNumbers, hallOfFame, car, pit, engineers, events, OwnerRules.defaults());
    }

    public Rules(RaceRules race, TimingRules timing, InjuryRules injuries, ProgressionRules progression, RetirementRules retirement, GenerationRules generation, ContractRules contracts, FinanceRules finance, UniverseRules universe, CareerRules career, MarketRules market, EconomyRules economy, AcademyRules academy, MidSeasonRules midSeason, CarNumberRules carNumbers, HallOfFameRules hallOfFame, CarRules car, PitRules pit, EngineerRules engineers){
        this(race, timing, injuries, progression, retirement, generation, contracts, finance, universe, career, market, economy, academy, midSeason, carNumbers, hallOfFame, car, pit, engineers, EventRules.defaults());
    }

    public Rules(RaceRules race, TimingRules timing, InjuryRules injuries, ProgressionRules progression, RetirementRules retirement, GenerationRules generation, ContractRules contracts, FinanceRules finance, UniverseRules universe, CareerRules career, MarketRules market, EconomyRules economy, AcademyRules academy, MidSeasonRules midSeason, CarNumberRules carNumbers, HallOfFameRules hallOfFame, CarRules car){
        this(race, timing, injuries, progression, retirement, generation, contracts, finance, universe, career, market, economy, academy, midSeason, carNumbers, hallOfFame, car, PitRules.defaults());
    }

    public Rules(RaceRules race, TimingRules timing, InjuryRules injuries, ProgressionRules progression, RetirementRules retirement, GenerationRules generation, ContractRules contracts, FinanceRules finance, UniverseRules universe, CareerRules career, MarketRules market, EconomyRules economy, AcademyRules academy, MidSeasonRules midSeason, CarNumberRules carNumbers, HallOfFameRules hallOfFame, CarRules car, PitRules pit){
        this(race, timing, injuries, progression, retirement, generation, contracts, finance, universe, career, market, economy, academy, midSeason, carNumbers, hallOfFame, car, pit, EngineerRules.defaults());
    }

    // With the default car rules
    public Rules(RaceRules race, TimingRules timing, InjuryRules injuries, ProgressionRules progression, RetirementRules retirement, GenerationRules generation, ContractRules contracts, FinanceRules finance, UniverseRules universe, CareerRules career, MarketRules market, EconomyRules economy, AcademyRules academy, MidSeasonRules midSeason, CarNumberRules carNumbers, HallOfFameRules hallOfFame){
        this(race, timing, injuries, progression, retirement, generation, contracts, finance, universe, career, market, economy, academy, midSeason, carNumbers, hallOfFame, CarRules.defaults());
    }
}
