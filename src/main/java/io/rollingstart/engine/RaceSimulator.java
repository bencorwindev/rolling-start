package io.rollingstart.engine;

import io.rollingstart.DiceRoller;
import io.rollingstart.FinishStatus;
import io.rollingstart.Lineup;
import io.rollingstart.RaceEntry;
import io.rollingstart.RaceResult;
import io.rollingstart.RaceRules;
import io.rollingstart.ScoringSystem;
import io.rollingstart.Season;
import io.rollingstart.Series;
import io.rollingstart.Team;
import io.rollingstart.TeamRatingSnapshot;
import io.rollingstart.TimingRules;
import io.rollingstart.Track;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;

// Runs races for the next round of the current season. Lineups must already be
// set; the simulator rolls the dice and hands World a result, which World
// validates before storing.
//
// For each race:
//   1. Every car's effective rating = the season's starting driver and team
//      ratings plus their adjustments for the track type.
//   2. Qualifying: roll the die; a DNQ roll means no race. The rest rank by
//      roll x effective rating into the grid.
//   3. Race: starters roll again; Rules turn the roll into a status. Race score =
//      roll x effective rating x (1 + grid bonus).
//   4. Order: statuses in listing order; by score within finishers and DNFs,
//      by qualifying within DNS, DNQ and DSQ. Points, pole and fastest lap follow.
//   5. Laps and times, cosmetic but driven by the scores.
// Scores are rounded to 2 decimals before ranking. Exact ties are settled by
// random draws.
//
// Dice are used in this order: qualifying rolls (car order), qualifying tie
// draws, race rolls (car order), race tie draws, fastest lap draw, DNF laps,
// then timing variation.
//
// A series with stages splits the race into equal stages. Who was running at each
// stage's end follows from the DNF laps, so those are drawn straight after the race
// rolls (the longest-lasting going to the best roll x rating). Each stage is then
// scored like a race of its own: every car still running rolls again, with a bonus
// from the qualifying grid for stage 1 and from the previous stage's order after
// that, scaled up as the laps run out (RaceRules.stageBonusPercent). The run to the
// finish uses the race roll with the bonus from the last stage's order. Stage points
// come from the scoring system; the disqualified forfeit theirs.
public final class RaceSimulator {
    private final DiceRoller dice;

    public RaceSimulator(DiceRoller dice){
        if(dice == null)
            throw new IllegalArgumentException("Dice roller must not be null");
        this.dice = dice;
    }

    // Runs every series that races in the next round
    public List<RaceResult> runRound(World world){
        Season season = currentSeason(world);
        int round = world.completedRounds() + 1;
        List<Long> racing = season.getCalendars().keySet().stream().filter(id -> season.trackFor(id, round).isPresent()).toList();
        List<RaceResult> results = new ArrayList<>();
        for(long seriesId : racing)
            results.add(runRace(world, seriesId));
        return List.copyOf(results);
    }

    // Runs one series' race in the next round and stores it in the world
    public RaceResult runRace(World world, long seriesId){
        Season season = currentSeason(world);
        int year = season.getYear();
        int round = world.completedRounds() + 1;
        if(round > season.roundCount())
            throw new IllegalStateException("Every round of " + year + " has run; close the season first");
        Series series = world.series(seriesId);
        long trackId = season.trackFor(seriesId, round)
            .orElseThrow(() -> new IllegalArgumentException(series.getName() + " has no race in round " + round));
        Track track = world.track(trackId);
        ScoringSystem scoring = world.scoringSystem(series.getScoringSystemId());
        RaceRules raceRules = world.getRules().race();
        TimingRules timing = world.getRules().timing();
        int totalLaps = world.totalLapsFor(seriesId, year, round);
        double distanceKm = (double) totalLaps * track.getLengthMetres() / 1000.0;
        List<Integer> stageEnds = Series.stageEndLaps(series.getStages(), totalLaps);

        List<Car> cars = new ArrayList<>();
        for(Team team : world.activeTeamsIn(seriesId)){
            Lineup lineup = world.lineupOf(team.getId(), year, round)
                .orElseThrow(() -> new IllegalStateException("Team " + team.getId() + " has no lineup for round " + round));
            TeamRatingSnapshot teamRating = season.startingTeamRating(team.getId())
                .orElseThrow(() -> new IllegalStateException("Team " + team.getId() + " has no starting rating"));
            // Shared cars: car k's crew sits in seats (k-1)·D to k·D-1; a crew with nobody doesn't start
            int perCar = series.getDriversPerCar();
            List<java.util.OptionalLong> seats = lineup.getSeats();
            int teamSeats = series.seatsPerTeam();
            for(int first = 0; first < teamSeats; first += perCar){
                List<Member> crew = new ArrayList<>();
                List<Integer> crewSeats = new ArrayList<>();
                for(int i = first; i < Math.min(first + perCar, seats.size()); i++)
                    crewSeats.add(i);
                if(first == 0)
                    for(int i = teamSeats; i < seats.size(); i++)
                        crewSeats.add(i);   // an endurance driver joins the first car
                for(int i : crewSeats)
                    if(seats.get(i).isPresent()){
                        long driverId = seats.get(i).getAsLong();
                        double driverRating = season.startingDriverRating(driverId)
                            .orElseThrow(() -> new IllegalStateException("Driver " + driverId + " has no starting rating"));
                        crew.add(new Member(driverId, driverRating, world.driver(driverId).getTrackAdjustments().getAdjustment(track.getTrackType())));
                    }
                if(!crew.isEmpty())
                    cars.add(new Car(crew, perCar == 1 ? 0 : first / perCar + 1, team.getId(), teamRating.rating(), teamRating.trackAdjustments().getAdjustment(track.getTrackType())));
            }
        }
        // Guest entries: one car each, with a driver from another series
        for(io.rollingstart.GuestEntry guest : world.guestEntries(seriesId, year, round)){
            TeamRatingSnapshot teamRating = season.startingTeamRating(guest.teamId())
                .orElseThrow(() -> new IllegalStateException("Team " + guest.teamId() + " has no starting rating"));
            double driverRating = season.startingDriverRating(guest.driverId())
                .orElseThrow(() -> new IllegalStateException("Driver " + guest.driverId() + " has no starting rating"));
            cars.add(new Car(List.of(new Member(guest.driverId(), driverRating, world.driver(guest.driverId()).getTrackAdjustments().getAdjustment(track.getTrackType()))),
                0, guest.teamId(), teamRating.rating(), teamRating.trackAdjustments().getAdjustment(track.getTrackType())));
        }
        if(cars.isEmpty())
            throw new IllegalStateException(series.getName() + " has no drivers in round " + round);

        qualify(cars, raceRules, series.getCarsPerTeam() * series.getMaxTeams());
        List<Car> grid = cars.stream().filter(c -> c.gridPosition > 0).sorted(Comparator.comparingInt(c -> c.gridPosition)).toList();
        for(Car car : grid)
            car.gridBonus = raceRules.gridBonusPercent(car.gridPosition, grid.size());
        for(Car car : cars){
            if(car.gridPosition == 0){
                car.status = FinishStatus.DNQ;
                continue;
            }
            car.raceRoll = dice.roll(raceRules.dieSides());
            car.status = raceRules.statusFor(car.raceRoll, distanceKm);
            car.raceScore = round2(car.raceRoll * car.effective * (1 + car.gridBonus / 100.0));
        }
        if(!stageEnds.isEmpty())
            runStages(cars, grid, stageEnds, totalLaps, raceRules, scoring, timing);

        List<Car> order = finishingOrder(cars);
        int position = 1;
        for(Car car : order)
            if(car.status.hasRacePosition())
                car.position = position++;
        awardFastestLap(order, scoring);
        for(Car car : order)
            car.points = (car.status.isClassified() ? scoring.pointsForPosition(car.position) : 0)
                + (car.gridPosition == 1 ? scoring.getPoleBonus() : 0) + (car.fastestLap ? scoring.getFastestLapBonus() : 0) + car.stagePoints;
        assignLaps(order, totalLaps, timing, stageEnds.isEmpty());
        assignTimes(order, totalLaps, world.lapMillisFor(seriesId, track), timing);

        return world.addRaceResult(seriesId, order.stream().flatMap(c -> c.toEntries().stream()).toList());
    }

    private static Season currentSeason(World world){
        if(world.phase() != World.Phase.IN_SEASON)
            throw new IllegalStateException("Races only run during a season");
        return world.currentSeason().get();
    }

    // The grid holds at most `cap` cars (cars per team × maximum teams); with guests the
    // slowest qualifiers beyond it miss the race
    private void qualify(List<Car> cars, RaceRules raceRules, int cap){
        for(Car car : cars){
            car.qualifyingRoll = dice.roll(raceRules.dieSides());
            car.qualifyingScore = round2(car.qualifyingRoll * car.effective);
        }
        List<Car> qualifiers = cars.stream().filter(c -> !raceRules.isDnq(c.qualifyingRoll)).toList();
        List<Car> grid = rank(qualifiers, Comparator.comparingDouble((Car c) -> c.qualifyingScore).reversed());
        for(int i = 0; i < Math.min(cap, grid.size()); i++)
            grid.get(i).gridPosition = i + 1;
    }

    // Statuses in listing order; finishers and DNFs by race score (ties drawn),
    // DNS and DSQ in grid order, DNQ in qualifying order (ties drawn)
    private List<Car> finishingOrder(List<Car> cars){
        List<Car> order = new ArrayList<>();
        for(FinishStatus status : FinishStatus.values()){
            List<Car> group = cars.stream().filter(c -> c.status == status).toList();
            if(status.ordersByScore())
                order.addAll(rank(group, Comparator.comparingDouble((Car c) -> c.raceScore).reversed()));
            else if(status == FinishStatus.DNQ)
                order.addAll(rank(group, Comparator.comparingDouble((Car c) -> c.qualifyingScore).reversed()));
            else
                order.addAll(group.stream().sorted(Comparator.comparingInt(c -> c.gridPosition)).toList());
        }
        return order;
    }

    // Highest race roll among classified cars, then highest effective rating, then a
    // draw. A holder outside the scoring system's cutoff means nobody gets it.
    private void awardFastestLap(List<Car> order, ScoringSystem scoring){
        List<Car> eligible = order.stream().filter(c -> c.status.isEligibleForFastestLap()).toList();
        if(eligible.isEmpty())
            return;
        int bestRoll = eligible.stream().mapToInt(c -> c.raceRoll).max().getAsInt();
        double bestRating = eligible.stream().filter(c -> c.raceRoll == bestRoll).mapToDouble(c -> c.effective).max().getAsDouble();
        List<Car> contenders = eligible.stream().filter(c -> c.raceRoll == bestRoll && c.effective == bestRating).toList();
        Car holder = contenders.size() == 1 ? contenders.get(0) : contenders.get(dice.draw(contenders.size()));
        if(scoring.isEligibleForFastestLap(holder.position))
            holder.fastestLap = true;
    }

    // Finishers run the distance (lapped ones are trimmed in assignTimes). Classified
    // DNFs retire in the last part of the race, unclassified DNFs earlier; within each
    // group laps are sorted so nobody listed higher completed fewer. DSQ cars ran the
    // full distance; DNS cars none.
    // Stage cars before the race scores: DNF laps first (longest-lasting to the best roll x
    // rating, grid order breaking ties), then each stage among the cars still running, then
    // each starter's bonus and race score for the run to the finish
    private void runStages(List<Car> cars, List<Car> grid, List<Integer> ends, int totalLaps, RaceRules raceRules, ScoringSystem scoring, TimingRules timing){
        List<Car> byRaw = cars.stream().filter(c -> c.gridPosition > 0)
            .sorted(Comparator.comparingDouble((Car c) -> -c.raceRoll * c.effective).thenComparingInt(c -> c.gridPosition)).toList();
        drawDnfLaps(byRaw, totalLaps, timing);
        java.util.Map<Car, Integer> previous = new java.util.HashMap<>();
        for(Car car : grid){
            previous.put(car, car.gridPosition);
            car.stageRolls = new int[ends.size()];
            car.stagePositions = new int[ends.size()];
        }
        int previousCount = grid.size();
        for(int k = 0; k < ends.size(); k++){
            int end = ends.get(k);
            int remaining = totalLaps - (k == 0 ? 0 : ends.get(k - 1));
            List<Car> running = grid.stream().filter(c -> runningAt(c, end)).toList();
            java.util.Map<Car, Double> scores = new java.util.HashMap<>();
            for(Car car : running){
                car.stageRolls[k] = dice.roll(raceRules.dieSides());
                double bonus = raceRules.stageBonusPercent(previous.get(car), previousCount, totalLaps, remaining);
                scores.put(car, round2(car.stageRolls[k] * car.effective * (1 + bonus / 100.0)));
            }
            List<Car> ranked = rank(running, Comparator.comparingDouble((Car c) -> scores.get(c)).reversed());
            java.util.Map<Car, Integer> positions = new java.util.HashMap<>();
            for(int i = 0; i < ranked.size(); i++){
                Car car = ranked.get(i);
                car.stagePositions[k] = i + 1;
                positions.put(car, i + 1);
                if(car.status != FinishStatus.DSQ)
                    car.stagePoints += scoring.stagePointsForPosition(i + 1);
            }
            previous = positions;
            previousCount = ranked.size();
        }
        int lastEnd = ends.get(ends.size() - 1);
        for(Car car : grid){
            Integer position = previous.get(car);
            car.gridBonus = position == null ? 0 : raceRules.stageBonusPercent(position, previousCount, totalLaps, totalLaps - lastEnd);
            car.raceScore = round2(car.raceRoll * car.effective * (1 + car.gridBonus / 100.0));
        }
    }

    private static boolean runningAt(Car car, int lap){
        return switch(car.status){
            case FINISHED, DSQ -> true;
            case DNF_CLASSIFIED, DNF_NOT_CLASSIFIED -> car.laps >= lap;
            default -> false;
        };
    }

    private void drawDnfLaps(List<Car> order, int totalLaps, TimingRules timing){
        int classifiedFrom = timing.classifiedDnfMinLaps(totalLaps);
        assignDnfLaps(order, FinishStatus.DNF_CLASSIFIED, classifiedFrom, totalLaps - 1);
        assignDnfLaps(order, FinishStatus.DNF_NOT_CLASSIFIED, 0, Math.max(0, classifiedFrom - 1));
    }

    private void assignLaps(List<Car> order, int totalLaps, TimingRules timing, boolean drawDnfs){
        if(drawDnfs)
            drawDnfLaps(order, totalLaps, timing);
        for(Car car : order){
            if(car.status == FinishStatus.FINISHED || car.status == FinishStatus.DSQ)
                car.laps = totalLaps;
            else if(car.status == FinishStatus.DNS)
                car.laps = 0;
        }
    }

    private void assignDnfLaps(List<Car> order, FinishStatus status, int minLaps, int maxLaps){
        List<Car> group = order.stream().filter(c -> c.status == status).toList();
        List<Integer> laps = new ArrayList<>();
        for(int i = 0; i < group.size(); i++)
            laps.add(maxLaps <= minLaps ? minLaps : minLaps + dice.roll(maxLaps - minLaps + 1) - 1);
        laps.sort(Comparator.reverseOrder());
        for(int i = 0; i < group.size(); i++)
            group.get(i).laps = laps.get(i);
    }

    // The leader's time is the distance at the average lap time, varied slightly.
    // Each finisher's projected full-distance time adds an interval to the car ahead:
    // the score difference scaled by gapFactor, varied, and never under a random
    // minimum. A car whose projected time is behind takes the flag on the first lap
    // it completes after the leader finishes, so far-back cars end up lapped.
    private void assignTimes(List<Car> order, int totalLaps, double lapMillis, TimingRules timing){
        List<Car> finishers = order.stream().filter(c -> c.status == FinishStatus.FINISHED).toList();
        if(finishers.isEmpty())
            return;
        Car leader = finishers.get(0);
        double leaderTime = totalLaps * lapMillis * (1 + dice.between(-timing.leaderTimeVariation(), timing.leaderTimeVariation()));
        leader.timeMillis = Math.max(1, Math.round(leaderTime));
        leaderTime = leader.timeMillis;
        double projected = leaderTime;
        for(int i = 1; i < finishers.size(); i++){
            Car ahead = finishers.get(i - 1);
            Car car = finishers.get(i);
            double scoreGap = leader.raceScore > 0 ? (ahead.raceScore - car.raceScore) / leader.raceScore : 0;
            double interval = leaderTime * timing.gapFactor() * scoreGap * (1 + dice.between(-timing.gapVariation(), timing.gapVariation()));
            double minimum = dice.between(timing.minIntervalSeconds(), timing.maxIntervalSeconds()) * 1000.0;
            projected += Math.max(interval, minimum);
            double pace = projected / totalLaps;
            int laps = Math.min(totalLaps, (int) Math.floor(leaderTime / pace) + 1);
            car.laps = laps;
            car.timeMillis = laps == totalLaps ? Math.round(projected) : Math.round(laps * pace);
        }
    }

    // Sorts by the comparator, settling runs of exact ties with random draws
    private List<Car> rank(List<Car> cars, Comparator<Car> comparator){
        List<Car> sorted = new ArrayList<>(cars);
        sorted.sort(comparator);
        List<Car> ranked = new ArrayList<>();
        int i = 0;
        while(i < sorted.size()){
            int j = i + 1;
            while(j < sorted.size() && comparator.compare(sorted.get(i), sorted.get(j)) == 0)
                j++;
            List<Car> tied = new ArrayList<>(sorted.subList(i, j));
            while(!tied.isEmpty())
                ranked.add(tied.remove(tied.size() == 1 ? 0 : dice.draw(tied.size())));
            i = j;
        }
        return ranked;
    }

    private static double round2(double value){
        return Math.round(value * 100.0) / 100.0;
    }

    // A driver in a car, with their starting rating and track adjustment
    private record Member(long driverId, double rating, double adjustment){}

    // One car's race in progress: a single driver, or a shared car's crew
    private static final class Car {
        final List<Member> crew;
        final int car;               // 0 without shared cars, else the car within the team
        final long teamId;
        final double teamRating;
        final double teamAdjustment;
        final double effective;
        int qualifyingRoll;
        double qualifyingScore;
        int gridPosition;            // 0 for a DNQ
        double gridBonus;
        int raceRoll;
        double raceScore;
        FinishStatus status;
        int position;                // 0 without a race position
        boolean fastestLap;
        int points;
        int laps;
        long timeMillis;
        int[] stageRolls = new int[0];
        int[] stagePositions = new int[0];
        int stagePoints;

        // Effective rating: the crew's average rating with their adjustments, plus the team's
        Car(List<Member> crew, int car, long teamId, double teamRating, double teamAdjustment){
            this.crew = List.copyOf(crew);
            this.car = car;
            this.teamId = teamId;
            this.teamRating = teamRating;
            this.teamAdjustment = teamAdjustment;
            double drivers = crew.stream().mapToDouble(m -> m.rating() + m.adjustment()).average().getAsDouble();
            this.effective = Math.round((drivers + teamRating + teamAdjustment) * 100.0) / 100.0;
        }

        // One entry per crew member, sharing the car's result
        List<RaceEntry> toEntries(){
            return crew.stream().map(this::toEntry).toList();
        }

        RaceEntry toEntry(Member member){
            boolean raced = status != FinishStatus.DNQ;
            return new RaceEntry(member.driverId(), teamId, member.rating(), member.adjustment(), teamRating, teamAdjustment,
                qualifyingRoll, qualifyingScore,
                raced ? OptionalInt.of(gridPosition) : OptionalInt.empty(),
                raced ? OptionalInt.of(raceRoll) : OptionalInt.empty(),
                raced ? OptionalDouble.of(gridBonus) : OptionalDouble.empty(),
                raced ? OptionalDouble.of(raceScore) : OptionalDouble.empty(),
                raced ? OptionalInt.of(laps) : OptionalInt.empty(),
                status == FinishStatus.FINISHED ? OptionalLong.of(timeMillis) : OptionalLong.empty(),
                status,
                position > 0 ? OptionalInt.of(position) : OptionalInt.empty(),
                points, gridPosition == 1, fastestLap,
                java.util.Arrays.stream(stageRolls).boxed().toList(), java.util.Arrays.stream(stagePositions).boxed().toList(), stagePoints, car);
        }
    }
}
