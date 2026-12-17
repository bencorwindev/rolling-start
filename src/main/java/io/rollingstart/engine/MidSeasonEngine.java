package io.rollingstart.engine;

import io.rollingstart.AbsenceReason;
import io.rollingstart.DiceRoller;
import io.rollingstart.Driver;
import io.rollingstart.DriverStatus;
import io.rollingstart.InjuryRules;
import io.rollingstart.MidSeasonRules;
import io.rollingstart.SeatContract;
import io.rollingstart.Season;
import io.rollingstart.Series;
import io.rollingstart.Team;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;

// Everything that happens between races, before the next round:
//   1. Injuries and illness, rolled for every active driver not already absent
//      whose series races this round (their race team's, else their reserve
//      team's); free agents roll every round, as their injuries matter for
//      signing. Each becomes an absence from that team, or none. Its length is
//      counted in that series' races (rounds for a free agent), so a driver out
//      for two races misses two of their own races; any part running past the
//      season's end counts rounds of the next season.
//   2. Lineups. Each team fields its available contracted drivers, then fills
//      gaps: reserves first (highest rated first), then its organization's
//      academy drivers (highest rated first), then an empty seat. A stand-in who
//      races for another team is called up, and that team then needs a stand-in
//      of its own; this repeats until no seat can be filled.
// Claims on the same driver: being a team's reserve beats an academy claim;
// among teams making the same kind of claim, higher tier goes first, then higher
// pyramid prestige. A driver standing in for one team can't be called away again.
// 1.3.1: a stand-in must be eligible to race in the series (World.mayRaceIn).
// Exact rating ties are drawn.
//
// Before injuries, mid-season drops and their permanent replacements run (see MidSeasonMarket).
public final class MidSeasonEngine {
    private final DiceRoller dice;
    private final MidSeasonMarket moves;
    private final OfferEngine offers;

    public MidSeasonEngine(DiceRoller dice){
        if(dice == null)
            throw new IllegalArgumentException("Dice roller must not be null");
        this.dice = dice;
        this.moves = new MidSeasonMarket(dice);
        this.offers = new OfferEngine(dice);
    }

    public void prepareRound(World world){
        if(world.phase() != World.Phase.IN_SEASON)
            throw new IllegalStateException("Rounds are only prepared during a season");
        Season season = world.currentSeason().get();
        int round = world.completedRounds() + 1;
        if(round > season.roundCount())
            throw new IllegalStateException("Every round of " + season.getYear() + " has run; close the season first");
        moves.dropsAndReplacements(world);
        offers.keepBestDrivers(world);   // 2.0
        rollInjuries(world, season, round);
        setLineups(world, season, round);
        rollGuests(world, season, round);
    }

    // 2.0: drivers the owner leaves out of their next race, when somebody can stand in
    private void rest(World world, Season season, List<Team> racing, int year, int round){
        if(world.player().isEmpty())
            return;
        for(Team team : racing){
            if(!world.playerRuns(io.rollingstart.StaffArea.LINEUPS, team.getOrganizationId()))
                continue;
            List<Long> seats = world.raceDriversOf(team.getId(), year, round);
            int standIns = available(world, team, true, Map.of(), year, round).size() + available(world, team, false, Map.of(), year, round).size()
                - (int) seats.stream().filter(d -> world.absenceCovering(d, year, round).isPresent()).count();
            for(long d : seats)
                if(world.player().get().getResting().contains(d)){
                    if(standIns > 0 && world.absenceCovering(d, year, round).isEmpty()){
                        world.addAbsence(d, OptionalLong.of(team.getId()), year, round, AbsenceReason.RESTED);
                        standIns--;
                    }
                    world.restDriver(d, false);
                }
        }
    }

    private void rollInjuries(World world, Season season, int round){
        InjuryRules injuries = world.getRules().injuries();
        int year = season.getYear();
        for(Driver driver : List.copyOf(world.drivers())){
            if(driver.getStatus() == DriverStatus.RETIRED || world.absenceCovering(driver.getId(), year, round).isPresent())
                continue;
            OptionalLong team = absentFrom(world, driver.getId(), year, round);
            Optional<Long> seriesId = team.isPresent() ? Optional.of(world.team(team.getAsLong()).getSeriesId()) : Optional.empty();
            if(seriesId.isPresent() && season.trackFor(seriesId.get(), round).isEmpty())
                continue;   // their series has the weekend off
            AbsenceReason reason;
            double continueChance;
            if(injuries.injuryChance() > 0 && dice.chance(injuries.injuryChance())){
                reason = AbsenceReason.INJURY;
                continueChance = injuries.injuryContinueChance();
            }
            else if(injuries.illnessChance() > 0 && dice.chance(injuries.illnessChance())){
                reason = AbsenceReason.ILLNESS;
                continueChance = injuries.illnessContinueChance();
            }
            else
                continue;
            int length = 1;
            while(continueChance > 0 && dice.chance(continueChance))
                length++;
            AbsenceEnd end = absenceEnd(season, round, seriesId, length);
            world.addAbsence(driver.getId(), team, end.season(), end.round(), reason);
        }
    }

    // The last season and round of an absence starting this round and lasting `length` of the
    // series' races (every round for a driver with no series); any part past the season's
    // end counts rounds of the next season
    public record AbsenceEnd(int season, int round){}
    public static AbsenceEnd absenceEnd(Season season, int round, Optional<Long> seriesId, int length){
        if(length < 1)
            throw new IllegalArgumentException("An absence lasts at least one race");
        List<Integer> counting = new ArrayList<>();
        for(int r = round; r <= season.roundCount(); r++)
            if(seriesId.isEmpty() || season.trackFor(seriesId.get(), r).isPresent())
                counting.add(r);
        return length <= counting.size() ? new AbsenceEnd(season.getYear(), counting.get(length - 1))
            : new AbsenceEnd(season.getYear() + 1, length - counting.size());
    }

    // Guest entries (1.2): for each race this weekend open to guests, every team whose own
    // series has the weekend off (and whose organization isn't in debt) rolls to enter one
    // car, more likely from a prestigious series; it brings its highest-rated race driver
    // who is free. Teams roll in ID order, races in series order; a team enters at most once.
    private void rollGuests(World world, Season season, int round){
        MidSeasonRules rules = world.getRules().midSeason();
        if(rules.guestChance() <= 0)
            return;
        int year = season.getYear();
        for(Series host : world.allSeries()){
            if(!season.getCalendars().containsKey(host.getId()) || season.trackFor(host.getId(), round).isEmpty() || !season.openToGuests(host.getId(), round))
                continue;
            for(Team team : world.teams()){
                if(team.getStatus() != io.rollingstart.TeamStatus.ACTIVE)
                    continue;
                Series own = world.series(team.getSeriesId());
                if(world.hostOf(own.getId()).getId() == world.hostOf(host.getId()).getId() || world.discipline(own.getId()) != world.discipline(host.getId()))
                    continue;   // 1.3: guests race the same discipline
                if(season.getCalendars().containsKey(own.getId()) && season.trackFor(own.getId(), round).isPresent())
                    continue;   // its own series races this weekend
                if(world.organization(team.getOrganizationId()).getBalance() < 0)
                    continue;   // no money for one-offs
                if(world.guestEntries().stream().anyMatch(g -> g.season() == year && g.round() == round && g.teamId() == team.getId()))
                    continue;
                double weight = world.pyramid(own.getPyramidId()).getPrestige() * world.getRules().market().tierScore(own.getTier());
                double chance = rules.guestChance() * (1 - rules.guestPrestigeWeight() + rules.guestPrestigeWeight() * weight);
                if(!dice.chance(chance))
                    continue;
                Optional<Long> driver = world.raceDriversOf(team.getId(), year, round).stream()
                    .filter(d -> world.openToGender(d, host.getId()) && world.absenceCovering(d, year, round).isEmpty() && world.lineupOfDriver(d, year, round).isEmpty() && !world.isGuest(d, year, round))
                    .max(Comparator.comparingDouble((Long d) -> world.driver(d).getRating()).thenComparing(Comparator.reverseOrder()));
                driver.ifPresent(d -> world.addGuestEntry(host.getId(), team.getId(), d));
            }
        }
    }

    // The team the driver is absent from: their race team, else their reserve team, else none
    private static OptionalLong absentFrom(World world, long driverId, int year, int round){
        Optional<SeatContract> race = world.raceContractOf(driverId, year, round);
        if(race.isPresent())
            return OptionalLong.of(race.get().getTeamId());
        Optional<SeatContract> reserve = world.reserveContractOf(driverId, year, round);
        return reserve.isPresent() ? OptionalLong.of(reserve.get().getTeamId()) : OptionalLong.empty();
    }

    private void setLineups(World world, Season season, int round){
        int year = season.getYear();
        List<Team> racing = new ArrayList<>();
        for(Series series : world.allSeries())
            if(season.getCalendars().containsKey(series.getId()) && season.trackFor(series.getId(), round).isPresent())
                racing.addAll(world.activeTeamsIn(series.getId()));
        racing.sort(Comparator.comparingInt((Team t) -> world.series(t.getSeriesId()).getTier())
            .thenComparing(Comparator.comparingDouble((Team t) -> world.pyramid(world.series(t.getSeriesId()).getPyramidId()).getPrestige()).reversed())
            .thenComparingLong(Team::getId));

        rest(world, season, racing, year, round);

        // Seats in car order; a contracted driver keeps their car, and a stand-in takes
        // the car of the driver they replace (null = open)
        Map<Long, List<Long>> seats = new LinkedHashMap<>();
        for(Team team : racing){
            List<Long> cars = new ArrayList<>();
            for(long driverId : world.raceDriversOf(team.getId(), year, round))
                cars.add(world.absenceCovering(driverId, year, round).isEmpty() ? driverId : null);
            while(cars.size() < world.series(team.getSeriesId()).seatsPerTeam())
                cars.add(null);
            seats.put(team.getId(), cars);
        }
        Map<Long, Long> standingIn = new HashMap<>();

        // Reserves are always used up first: a call-up can open a seat at a team whose
        // reserve turn has passed, so reserve passes repeat until nothing changes, and
        // an academy pass runs only then (and reserves get another go after it)
        while(fillPass(world, season, racing, true, seats, standingIn, year, round)
                || fillPass(world, season, racing, false, seats, standingIn, year, round)){
        }

        Map<Long, List<OptionalLong>> lineups = new LinkedHashMap<>();
        java.util.Set<Long> seated = new java.util.HashSet<>();
        seats.values().forEach(list -> list.stream().filter(java.util.Objects::nonNull).forEach(seated::add));
        for(Team team : racing){
            List<OptionalLong> list = new ArrayList<>(seats.get(team.getId()).stream().map(d -> d == null ? OptionalLong.empty() : OptionalLong.of(d)).toList());
            // An endurance driver joins the first car when free this weekend
            world.enduranceDriverOf(team.getId(), year, round).ifPresent(d ->
                list.add(world.enduranceDriverAvailable(d, year, round) && !seated.contains(d) ? OptionalLong.of(d) : OptionalLong.empty()));
            lineups.put(team.getId(), list);
        }
        world.setLineups(lineups);
    }

    // One pass over the teams in order, filling open seats from reserves or academy drivers; true if any seat was filled
    private boolean fillPass(World world, Season season, List<Team> racing, boolean reservePass, Map<Long, List<Long>> seats, Map<Long, Long> standingIn, int year, int round){
        boolean filled = false;
        for(Team team : racing){
            List<Long> cars = seats.get(team.getId());
            if(!cars.contains(null))
                continue;
            // A seat opened earlier in this academy pass goes to a free reserve on the next reserve pass
            if(!reservePass && !available(world, team, true, standingIn, year, round).isEmpty())
                continue;
            for(long driverId : candidates(world, team, reservePass, seats, standingIn, year, round)){
                int open = cars.indexOf(null);
                if(open < 0)
                    break;
                callUpIfRacingElsewhere(world, season, driverId, team, seats, year, round);
                cars.set(open, driverId);
                standingIn.put(driverId, team.getId());
                filled = true;
            }
        }
        return filled;
    }

    // The team's reserves (reserve pass) or its organization's academy drivers, who
    // are free to stand in, best rated first with exact ties drawn
    private List<Long> candidates(World world, Team team, boolean reservePass, Map<Long, List<Long>> seats, Map<Long, Long> standingIn, int year, int round){
        if(!world.playerRuns(io.rollingstart.StaffArea.LINEUPS, team.getOrganizationId()))
            return bestRatedFirst(world, available(world, team, reservePass, standingIn, year, round));
        // 2.0: the owner's order, reserves and academy drivers together; whoever isn't in it comes after
        List<Long> all = new ArrayList<>(available(world, team, true, standingIn, year, round));
        all.addAll(available(world, team, false, standingIn, year, round));
        List<Long> chosen = world.player().get().getStandIns().getOrDefault(team.getId(), List.of());
        List<Long> ranked = new ArrayList<>(chosen.stream().filter(all::contains).toList());
        ranked.addAll(bestRatedFirst(world, all.stream().filter(d -> !chosen.contains(d)).toList()));
        return ranked;
    }

    // The free reserves or academy drivers, unordered (no dice)
    private static List<Long> available(World world, Team team, boolean reservePass, Map<Long, Long> standingIn, int year, int round){
        List<Long> reserves = world.reservesOf(team.getId(), year, round);
        List<Long> pool = reservePass ? reserves
            : world.academyMembers(team.getOrganizationId(), year).stream().filter(d -> !reserves.contains(d)).toList();
        List<Long> free = new ArrayList<>();
        for(long driverId : pool)
            if(!standingIn.containsKey(driverId) && world.canStandIn(driverId, team.getId(), year, round, reservePass))
                free.add(driverId);
        return free;
    }

    // A stand-in with a race seat elsewhere leaves that team, if it races this round, through a recorded call-up
    private static void callUpIfRacingElsewhere(World world, Season season, long driverId, Team team, Map<Long, List<Long>> seats, int year, int round){
        Optional<SeatContract> raceSeat = world.raceContractOf(driverId, year, round);
        if(raceSeat.isEmpty() || raceSeat.get().getTeamId() == team.getId())
            return;
        long ownTeamId = raceSeat.get().getTeamId();
        if(season.trackFor(world.team(ownTeamId).getSeriesId(), round).isEmpty())
            return;
        world.addAbsence(driverId, OptionalLong.of(ownTeamId), year, round, AbsenceReason.CALL_UP);
        List<Long> ownSeats = seats.get(ownTeamId);
        if(ownSeats != null && ownSeats.contains(driverId))
            ownSeats.set(ownSeats.indexOf(driverId), null);
    }

    private List<Long> bestRatedFirst(World world, List<Long> drivers){
        List<Long> sorted = new ArrayList<>(drivers);
        Comparator<Long> byRating = Comparator.comparingDouble((Long id) -> world.driver(id).getRating()).reversed();
        sorted.sort(byRating);
        List<Long> ranked = new ArrayList<>();
        int i = 0;
        while(i < sorted.size()){
            int j = i + 1;
            while(j < sorted.size() && byRating.compare(sorted.get(i), sorted.get(j)) == 0)
                j++;
            List<Long> tied = new ArrayList<>(sorted.subList(i, j));
            while(!tied.isEmpty())
                ranked.add(tied.remove(tied.size() == 1 ? 0 : dice.draw(tied.size())));
            i = j;
        }
        return ranked;
    }
}
