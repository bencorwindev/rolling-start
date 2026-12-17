package io.rollingstart.engine;

import io.rollingstart.ContractRules;
import io.rollingstart.ContractType;
import io.rollingstart.DiceRoller;
import io.rollingstart.Driver;
import io.rollingstart.DriverStatus;
import io.rollingstart.OfferRefusal;
import io.rollingstart.OfferRules;
import io.rollingstart.Organization;
import io.rollingstart.SeatContract;
import io.rollingstart.Season;
import io.rollingstart.Series;
import io.rollingstart.StaffArea;
import io.rollingstart.Team;
import io.rollingstart.TeamStatus;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

// 2.0: an organization's offers to its own drivers for next season, ahead of the market (see
// OfferRules): the player's, and the staff's of every other organization.
public final class OfferEngine {
    private final DiceRoller dice;

    public OfferEngine(DiceRoller dice){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
    }

    // ---------------------------------------------------------------- what can be offered

    // Why a driver can't be offered anything by their organization now; empty when they can
    public static Optional<String> whyNot(World world, long driverId, long organizationId){
        Driver driver = world.driver(driverId);
        boolean inSeason = world.phase() == World.Phase.IN_SEASON;
        if(!inSeason && world.offseasonStep() != 7)
            return Optional.of("Offers are made during the season, or when contracts run out");
        if(driver.getStatus() == DriverStatus.RETIRED)
            return Optional.of("Retired");
        int now = world.currentSeason().get().getYear();
        OfferRules rules = world.getRules().offers();
        boolean reserve = reservePlace(world, driverId, organizationId).isPresent();   // whoever they race for
        if(world.signedAhead(driverId, now) && !reserve)
            return Optional.of("Already signed for " + (now + 1));
        Optional<SeatContract> seat = world.raceContractOf(driverId, now + 1, 1);
        if(seat.isPresent() && !reserve && world.team(seat.get().getTeamId()).getOrganizationId() != organizationId)
            return Optional.of("Signed elsewhere for " + (now + 1));
        if(seat.isPresent() && !reserve && inSeason && seat.get().getStartSeason() >= now)
            return Optional.of("In the first year of their contract");
        if(inSeason){
            int[] races = races(world, driverId, organizationId);
            if(races[0] < rules.openShare() * races[1] - 1e-9)
                return Optional.of("Too early: offers open after " + (int) Math.ceil(rules.openShare() * races[1] - 1e-9) + " races");
        }
        Optional<OfferRefusal> refusal = world.offerRefusal(driverId);
        if(refusal.isPresent()){
            if(!inSeason && refusal.get().offseason())
                return Optional.of("Turned you down");
            if(inSeason && refusal.get().times() >= rules.tries())
                return Optional.of("Turned you down; ask again in the offseason");
            if(inSeason && races(world, driverId, organizationId)[0] < refusal.get().racesRun() + rules.retryRaces())
                return Optional.of("Turned you down; ask again in " + (refusal.get().racesRun() + rules.retryRaces() - races(world, driverId, organizationId)[0]) + " races");
        }
        return Optional.empty();
    }

    // The organization's teams a driver could race for next season, with room for them
    public static List<Team> seats(World world, long driverId, long organizationId){
        int next = world.offerYear();
        Optional<SeatContract> signed = world.raceContractOf(driverId, next, 1);
        int newest = world.phase() == World.Phase.IN_SEASON ? next - 1 : next;
        if(signed.filter(c -> world.team(c.getTeamId()).getOrganizationId() != organizationId || c.getStartSeason() >= newest).isPresent())
            return List.of();   // racing elsewhere, or signed too recently
        Optional<Long> own = signed.map(SeatContract::getTeamId);
        return world.activeTeamsOf(organizationId).stream().filter(t -> world.openSeatsNextSeason(t.getId()) > 0 || own.filter(o -> o == t.getId()).isPresent())
            .filter(t -> world.mayRaceIn(driverId, t.getSeriesId()) && !world.isBarred(driverId, t.getSeriesId())).toList();
    }

    // Whether they could stay on as a reserve where they are one now
    public static Optional<Team> reservePlace(World world, long driverId, long organizationId){
        int next = world.offerYear();
        return world.currentDeal(driverId, organizationId).filter(c -> c.getType() == ContractType.RESERVE).map(c -> world.team(c.getTeamId()))
            .filter(t -> t.getStatus() == TeamStatus.ACTIVE && world.openToGender(driverId, t.getSeriesId()) && world.reserveContractOf(driverId, next, 1).isEmpty() && world.reservesOf(t.getId(), next, 1).size() < world.getRules().career().maxReservesPerTeam()
                && world.raceContractOf(driverId, next, 1).map(c -> world.reserveAllowed(t.getId(), c.getTeamId())).orElse(true));
    }

    public static long ask(World world, long driverId, Team team, ContractType type){
        long ask = FinanceEngine.salaryAsk(world, driverId, team.getId());
        return type == ContractType.RACE ? ask : Math.max(minimum(world, team, type), Math.round(ask * world.getRules().market().reserveAskShare()));
    }
    public static long minimum(World world, Team team, ContractType type){
        long minimum = world.minimumSalary(team.getId());
        return type == ContractType.RACE ? minimum : world.getRules().economy().minimumReserveSalary(minimum);
    }

    // The most the organization can promise a year: what's left once next season's salaries are
    // paid, with the driver's own current ones free again
    public static long most(World world, long driverId, Team team, ContractType type){
        long freed = world.raceContractOf(driverId, world.offerYear(), 1).filter(c -> world.team(c.getTeamId()).getOrganizationId() == team.getOrganizationId()).map(c -> c.salaryFor(world.offerYear())).orElse(0L);
        return Math.max(minimum(world, team, type), world.budgetNextSeason(team.getOrganizationId()) + freed);
    }

    // ---------------------------------------------------------------- the driver's answer

    // How likely they are to turn it down
    public static double refusal(World world, long driverId, Team team, ContractType type, long salary){
        OfferRules rules = world.getRules().offers();
        ContractRules contracts = world.getRules().contracts();
        Driver driver = world.driver(driverId);
        int now = world.currentSeason().get().getYear();
        Series target = world.series(team.getSeriesId());
        double chance = contracts.refuseBase();
        Optional<SeatContract> deal = world.currentDeal(driverId, team.getOrganizationId());
        Optional<Series> from = racesIn(world, driverId);
        boolean up = from.isPresent() && world.isStepUp(from.get().getId(), target.getId());
        if(type == ContractType.RACE){
            if(up)
                chance -= rules.stepUp();
            else if(from.isPresent() && !from.get().isTopTier() && position(world, driverId, from.get().getId()) <= contracts.outgrownTopPlaces())
                chance += contracts.refuseOutgrown();
            if(deal.filter(c -> c.getType() == ContractType.RACE).isEmpty())
                chance -= rules.promotion();
            if(from.isPresent() && world.seatScore(target) < world.seatScore(from.get()) - 1e-9)
                chance += Math.max(0, rules.lowerPrestige() - rules.veteranEase() * Math.max(0, driver.ageAtThisTime(now + 1) - rules.primeUntil()));
            double average = averageRating(world, target.getId());
            if(driver.getRating() > average && contracts.refuseWeakTeam() > 0 && contracts.weakTeamGap() > 0){
                double strength = MarketEngine.carStrength(world, team);
                double best = world.activeTeamsIn(target.getId()).stream().mapToDouble(t -> MarketEngine.carStrength(world, t)).max().orElse(strength);
                chance += contracts.refuseWeakTeam() * Math.min(1, Math.max(0, best - strength) / contracts.weakTeamGap());
            }
        }
        if(!target.isTopTier() && world.academyOf(driverId, now).filter(a -> a.getOrganizationId() != team.getOrganizationId()).isPresent())
            chance += contracts.refuseOtherAcademy();
        double pay = (double) salary / Math.max(1, ask(world, driverId, team, type));
        chance += pay < 1 ? rules.underpaid() * (1 - pay) : -Math.min(rules.mostOverpaid(), rules.overpaid() * (pay - 1));
        return Math.max(rules.leastRefusal(), Math.min(rules.mostRefusal(), chance));
    }

    // Makes the offer; empty if they turn it down, which is remembered
    public Optional<SeatContract> offer(World world, long organizationId, long driverId, long teamId, ContractType type, int seasons, long salary){
        Optional<String> reason = whyNot(world, driverId, organizationId);
        if(reason.isPresent())
            throw new IllegalStateException(world.driver(driverId).getName() + ": " + reason.get());
        Team team = world.team(teamId);
        if(team.getOrganizationId() != organizationId)
            throw new IllegalArgumentException(team.getName() + " isn't one of your teams");
        if(type == ContractType.RACE ? !seats(world, driverId, organizationId).contains(team) : reservePlace(world, driverId, organizationId).filter(t -> t.getId() == teamId).isEmpty())
            throw new IllegalStateException(team.getName() + " has no place for " + world.driver(driverId).getName() + " next season");
        if(salary < minimum(world, team, type))
            throw new IllegalArgumentException("The least you can pay is $" + minimum(world, team, type));
        if(salary > most(world, driverId, team, type))
            throw new IllegalArgumentException("You can promise up to $" + most(world, driverId, team, type) + " a year");
        if(!world.getRules().career().isValidContractLength(type, seasons))
            throw new IllegalArgumentException("Choose a contract length the rules allow");
        if(dice.chance(refusal(world, driverId, team, type, salary))){
            boolean offseason = world.phase() != World.Phase.IN_SEASON;
            int before = world.offerRefusal(driverId).filter(r -> r.offseason() == offseason).map(OfferRefusal::times).orElse(0);
            world.recordRefusal(new OfferRefusal(driverId, world.currentSeason().get().getYear(), offseason, before + 1, races(world, driverId, organizationId)[0]));
            return Optional.empty();
        }
        return Optional.of(world.signOwnDriver(driverId, teamId, type, seasons, salary));
    }

    // ---------------------------------------------------------------- the staff's offers

    // Before a round: now and then a team makes sure of its best driver before their contract ends
    public List<SeatContract> keepBestDrivers(World world){
        OfferRules rules = world.getRules().offers();
        List<SeatContract> signed = new ArrayList<>();
        if(!(rules.staffChance() > 0))
            return signed;
        Season season = world.currentSeason().get();
        int now = season.getYear(), round = world.completedRounds() + 1;
        Map<Long, Double> averages = new LinkedHashMap<>();
        for(Team team : List.copyOf(world.teams())){
            if(team.getStatus() != TeamStatus.ACTIVE || world.playerRuns(StaffArea.CONTRACTS, team.getOrganizationId()) || !season.getCalendars().containsKey(team.getSeriesId())
                    || season.trackFor(team.getSeriesId(), round).isEmpty())
                continue;   // only before the team's own races
            int races = season.raceCount(team.getSeriesId());
            if(world.resultsFor(now, team.getSeriesId()).size() < rules.openShare() * races - 1e-9)
                continue;
            Optional<Long> best = world.raceDriversOf(team.getId(), now, round).stream().max(Comparator.comparingDouble((Long d) -> worth(world, d)).thenComparing(Comparator.reverseOrder()));
            if(best.isEmpty() || world.raceContractOf(best.get(), now, round).get().getEndSeason() != now
                    || world.driver(best.get()).getRating() < averages.computeIfAbsent(team.getSeriesId(), s -> averageRating(world, s))
                    || whyNot(world, best.get(), team.getOrganizationId()).isPresent() || world.offerRefusal(best.get()).isPresent() || !seats(world, best.get(), team.getOrganizationId()).contains(team))
                continue;
            double left = Math.max(1, (1 - rules.openShare()) * races);
            if(dice.chance(1 - Math.pow(1 - rules.staffChance(), 1 / left)))
                staffOffer(world, best.get(), team).ifPresent(signed::add);
        }
        return signed;
    }

    // Step 7, before contracts are re-signed: free seats may go to the organization's own best
    // drivers below them, and a veteran who loses theirs may move to a lower-prestige team.
    // Returns the drivers whose seats were taken, whom their old team doesn't re-sign.
    public Set<Long> moveWithin(World world){
        OfferRules rules = world.getRules().offers();
        Set<Long> out = new HashSet<>();
        if(!(rules.moveChance() > 0))
            return out;
        int now = world.currentSeason().get().getYear(), last = world.currentSeason().get().roundCount();
        for(Organization o : List.copyOf(world.organizations())){
            if(!o.isActive() || world.activeTeamsOf(o.getId()).isEmpty() || world.playerRuns(StaffArea.CONTRACTS, o.getId()))
                continue;
            List<Team> teams = world.activeTeamsOf(o.getId()).stream().filter(t -> t.getFirstSeason() <= now)
                .sorted(Comparator.comparingDouble((Team t) -> -world.seatScore(world.series(t.getSeriesId()))).thenComparingLong(Team::getId)).toList();
            if(teams.size() < 2 && world.academyMembers(o.getId(), now).isEmpty())
                continue;
            Set<Long> own = new java.util.LinkedHashSet<>(world.academyMembers(o.getId(), now));
            teams.forEach(t -> own.addAll(world.raceDriversOf(t.getId(), now, last)));
            teams.forEach(t -> own.addAll(world.reservesOf(t.getId(), now, last)));
            for(Team team : teams){
                List<Long> leaving = world.raceDriversOf(team.getId(), now, last).stream().filter(d -> expires(world, d, team, now) && !out.contains(d))
                    .sorted(Comparator.comparingDouble(d -> worth(world, d))).toList();   // the weakest first
                int spare = world.openSeatsNextSeason(team.getId()) - leaving.size();
                double bar = averageRating(world, team.getSeriesId()) - rules.readyMargin();
                // Someone on the way up
                Optional<Long> ready = own.stream().filter(d -> comesUp(world, d, team) && world.driver(d).getRating() >= bar && canOffer(world, d, team))
                    .max(Comparator.comparingDouble((Long d) -> worth(world, d)).thenComparing(Comparator.reverseOrder()));
                if(ready.isEmpty() || (spare <= 0 && (leaving.isEmpty() || worth(world, ready.get()) <= worth(world, leaving.get(0)) + rules.readyMargin())) || !dice.chance(rules.moveChance()))
                    continue;
                if(staffOffer(world, ready.get(), team).isEmpty())
                    continue;
                if(spare <= 0)
                    out.add(leaving.get(0));
            }
            // Veterans on the way down
            for(long d : List.copyOf(own)){
                if(world.driver(d).getStatus() == DriverStatus.RETIRED || world.driver(d).ageAtThisTime(now + 1) < rules.veteranAge())
                    continue;
                Optional<Team> old = world.raceContractOf(d, now, last).map(c -> world.team(c.getTeamId())).filter(t -> t.getOrganizationId() == o.getId() && expires(world, d, t, now));
                if(old.isEmpty() || (!out.contains(d) && world.driver(d).getRating() >= averageRating(world, old.get().getSeriesId())))
                    continue;
                double stood = world.seatScore(world.series(old.get().getSeriesId()));
                Optional<Team> next = teams.stream().filter(t -> world.seatScore(world.series(t.getSeriesId())) < stood - 1e-9 && canOffer(world, d, t)
                    && world.driver(d).getRating() >= averageRating(world, t.getSeriesId()) - rules.readyMargin()
                    && world.openSeatsNextSeason(t.getId()) > world.raceDriversOf(t.getId(), now, last).stream().filter(x -> expires(world, x, t, now) && !out.contains(x) && worth(world, x) >= worth(world, d)).count()).findFirst();
                if(next.isEmpty() || !dice.chance(rules.moveChance()))
                    continue;
                if(staffOffer(world, d, next.get()).isPresent() && world.openSeatsNextSeason(next.get().getId()) < 0)
                    throw new IllegalStateException("A move overfilled " + next.get().getName());
            }
        }
        return out;
    }

    private static boolean canOffer(World world, long driverId, Team team){
        return whyNot(world, driverId, team.getOrganizationId()).isEmpty() && seats(world, driverId, team.getOrganizationId()).contains(team)
            && world.raceContractOf(driverId, world.offerYear(), 1).filter(c -> c.getTeamId() == team.getId()).isEmpty() && world.reserveDealsAllow(driverId, team.getId(), world.offerYear(), 1);
    }

    // Racing lower, in reserve or only in the academy, so a seat here is a step up
    private static boolean comesUp(World world, long driverId, Team team){
        if(world.driver(driverId).getStatus() == DriverStatus.RETIRED)
            return false;
        Optional<Series> from = racesIn(world, driverId);
        return from.isEmpty() || world.isStepUp(from.get().getId(), team.getSeriesId());
    }

    // Their ask, if the style's share of what's left for next season covers it
    private Optional<SeatContract> staffOffer(World world, long driverId, Team team){
        Organization o = world.organization(team.getOrganizationId());
        long limit = Math.max(0, FinanceEngine.salariesAllowed(world, o.getId()) - (o.getBalance() - world.budgetNextSeason(o.getId())));   // less what's promised
        long salary = Math.max(world.minimumSalary(team.getId()), Math.min(FinanceEngine.bid(world, driverId, team.getId()), Math.min(limit, most(world, driverId, team, ContractType.RACE))));
        return offer(world, o.getId(), driverId, team.getId(), ContractType.RACE, ContractEngine.raceLength(world, world.driver(driverId), world.offerYear(), dice), salary);
    }

    private static double worth(World world, long driverId){
        Driver driver = world.driver(driverId);
        return driver.getRating() + world.getRules().market().potentialWeight() * world.getRules().progression().potential(driver.ageAtThisTime(world.offerYear()), driver.isProdigy());
    }

    private static boolean expires(World world, long driverId, Team team, int now){
        return world.contractsOfDriver(driverId).stream().anyMatch(c -> c.getTeamId() == team.getId() && c.getType() == ContractType.RACE && !c.isTerminated() && c.getEndSeason() == now);
    }

    // ---------------------------------------------------------------- where things stand

    // The series of their race seat this season, or the one just played
    private static Optional<Series> racesIn(World world, long driverId){
        Season season = world.currentSeason().get();
        return world.raceContractOf(driverId, season.getYear(), Math.min(world.completedRounds() + 1, season.roundCount())).map(c -> world.series(world.team(c.getTeamId()).getSeriesId()));
    }

    private static int position(World world, long driverId, long seriesId){
        Season season = world.currentSeason().get();
        if(season.isClosed()){
            int position = world.resultPosition(driverId, season.getYear(), seriesId);
            return position > 0 ? position : Integer.MAX_VALUE;
        }
        return world.regularSeasonPositions(season.getYear(), seriesId).getOrDefault(driverId, Integer.MAX_VALUE);
    }

    private static double averageRating(World world, long seriesId){
        Season season = world.currentSeason().get();
        int round = Math.min(world.completedRounds() + 1, season.roundCount());
        return world.activeTeamsIn(seriesId).stream().flatMap(t -> world.raceDriversOf(t.getId(), season.getYear(), round).stream())
            .mapToDouble(d -> world.driver(d).getRating()).average().orElse(0);
    }

    // Races run and races in all, in the series the driver races in, else of the organization's best team
    private static int[] races(World world, long driverId, long organizationId){
        Season season = world.currentSeason().get();
        long series = racesIn(world, driverId).map(Series::getId).filter(s -> season.getCalendars().containsKey(s))
            .orElseGet(() -> world.currentDeal(driverId, organizationId).map(c -> world.team(c.getTeamId()).getSeriesId()).filter(s -> season.getCalendars().containsKey(s))
                .orElseGet(() -> world.activeTeamsOf(organizationId).stream().map(Team::getSeriesId).filter(s -> season.getCalendars().containsKey(s)).findFirst().orElse(-1L)));
        return series < 0 ? new int[]{0, 0} : new int[]{world.resultsFor(season.getYear(), series).size(), season.raceCount(series)};
    }
}
