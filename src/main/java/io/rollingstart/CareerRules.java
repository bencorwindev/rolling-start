package io.rollingstart;

// Contracts, academies, reserves, retirement, rookies and injuries.
public record CareerRules(
        int minRaceContractSeasons,
        int maxRaceContractSeasons,
        int reserveContractSeasons,
        int maxReservesPerTeam,
        int academyMaxJoinAge,
        int academyExitAge,
        int underperformancePlaces,       // finishing this many places below expected or worse
        int academyDropChanceAfter,       // consecutive underperforming seasons that risk a drop
        int academyDropCertainAfter,      // consecutive underperforming seasons that guarantee one
        int academyNoSeatSeasons,         // consecutive seasons without a seat before leaving
        int retirementRiskAge,            // unsigned drivers older than this become more likely to retire
        int minRookies,
        double injuredFreeAgentCalendarShare) {

    public CareerRules {
        if(minRaceContractSeasons < 1 || maxRaceContractSeasons < minRaceContractSeasons)
            throw new IllegalArgumentException("Race contract lengths must be at least 1 with maximum at least minimum");
        if(reserveContractSeasons < 1)
            throw new IllegalArgumentException("Reserve contracts must last at least 1 season");
        if(maxReservesPerTeam < 0)
            throw new IllegalArgumentException("Maximum reserves must not be negative");
        if(academyMaxJoinAge < 0 || academyExitAge <= academyMaxJoinAge)
            throw new IllegalArgumentException("Academy exit age must be above the maximum join age");
        if(underperformancePlaces < 1)
            throw new IllegalArgumentException("Underperformance must be at least 1 place");
        if(academyDropChanceAfter < 1 || academyDropCertainAfter < academyDropChanceAfter)
            throw new IllegalArgumentException("Academy drop seasons must be at least 1, certain no sooner than chance");
        if(academyNoSeatSeasons < 1)
            throw new IllegalArgumentException("Academy no-seat seasons must be at least 1");
        if(retirementRiskAge < 0)
            throw new IllegalArgumentException("Retirement risk age must not be negative");
        if(minRookies < 0)
            throw new IllegalArgumentException("Minimum rookies must not be negative");
        if(injuredFreeAgentCalendarShare < 0 || injuredFreeAgentCalendarShare > 1)
            throw new IllegalArgumentException("Injured free agent calendar share must be between 0 and 1");
    }

    public static CareerRules defaults(){
        return new CareerRules(1, 4, 1, 2, 23, 26, 2, 2, 3, 2, 23, 10, 0.10);
    }

    public boolean isValidContractLength(ContractType type, int seasons){
        if(type == null)
            throw new IllegalArgumentException("Contract type must not be null");
        return switch(type){
            case RACE -> seasons >= minRaceContractSeasons && seasons <= maxRaceContractSeasons;
            case RESERVE -> seasons == reserveContractSeasons;
            case ENDURANCE -> seasons == 1;
        };
    }

    // Races an injured free agent may still miss and sign: a share of the calendar, rounded half up
    public int maxInjuredRacesToSign(int calendarRaces){
        if(calendarRaces < 1)
            throw new IllegalArgumentException("Calendar must have at least 1 race");
        return java.math.BigDecimal.valueOf(injuredFreeAgentCalendarShare).multiply(java.math.BigDecimal.valueOf(calendarRaces))
            .setScale(0, java.math.RoundingMode.HALF_UP).intValueExact();
    }
}
