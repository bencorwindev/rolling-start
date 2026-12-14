package io.rollingstart;

// One team's money for one season, settled when the season closes. Sponsorship
// is a share of tier income plus prize money. Salaries cover every contract for
// the share of the team's races it covered; subsidies are what academy
// organizations paid toward them. Running costs come from the series' cars per
// team (none in seasons settled before 1.3). powertrainCost is
// what the team paid another organization or the independent supplier for its
// powertrain (2.0; none for a maker's own teams, spec series and earlier seasons).
// engineerSalaries are its race engineers' (2.0, only in Organization mode).
public record TeamFinances(
        long teamId,
        long tierIncome,
        long prizeMoney,
        long guaranteedSponsorship,
        long payDriverSponsorship,
        long resultsSponsorship,
        long randomSponsorship,
        long salaries,
        long subsidiesReceived,
        long runningCosts,
        long powertrainCost,
        long engineerSalaries) {

    public TeamFinances {
        for(long amount : new long[]{tierIncome, prizeMoney, guaranteedSponsorship, payDriverSponsorship, resultsSponsorship, randomSponsorship, salaries, subsidiesReceived, runningCosts, powertrainCost, engineerSalaries})
            if(amount < 0)
                throw new IllegalArgumentException("Amounts must not be negative");
        if(subsidiesReceived > salaries)
            throw new IllegalArgumentException("Subsidies cannot exceed salaries");
    }

    public long income(){
        return Math.addExact(Math.addExact(Math.addExact(tierIncome, prizeMoney), Math.addExact(guaranteedSponsorship, payDriverSponsorship)),
            Math.addExact(resultsSponsorship, randomSponsorship));
    }

    public long net(){
        return income() - (salaries - subsidiesReceived) - runningCosts - powertrainCost - engineerSalaries;
    }
}
