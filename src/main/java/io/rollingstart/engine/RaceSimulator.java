package io.rollingstart.engine;

import io.rollingstart.DiceRoller;
import io.rollingstart.Engineer;
import io.rollingstart.EventRules;
import io.rollingstart.FinishStatus;
import io.rollingstart.Lineup;
import io.rollingstart.RaceEntry;
import io.rollingstart.RaceResult;
import io.rollingstart.PitRules;
import io.rollingstart.RaceConditions;
import io.rollingstart.RaceRules;
import io.rollingstart.RaceRun;
import io.rollingstart.Rules;
import io.rollingstart.RaceStrategy;
import io.rollingstart.Stint;
import io.rollingstart.ScoringSystem;
import io.rollingstart.Season;
import io.rollingstart.Series;
import io.rollingstart.Team;
import io.rollingstart.TeamRatingSnapshot;
import io.rollingstart.TimingRules;
import io.rollingstart.Track;
import io.rollingstart.TrackType;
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
//
// In a series with pit stops (2.0) each car runs its race in stints on its series' tyres, each
// with its own roll; RaceStrategy turns those and the time lost to tyres and stops into the
// race score. The race roll still decides who finishes. DNF laps are drawn first.
//
// Weather comes before the race rolls (it makes retiring likelier) and safety cars after them,
// as cars stopping on track bring them out. Either way RaceRun then works the race out lap by lap.
public final class RaceSimulator {
    private static final double AVERAGE_ENGINEER = 1.5, BEST_ENGINEER = 3;

    // The race being run's pit stops; null without
    private record Pits(RaceStrategy strategy, PitRules rules, double center, int totalLaps){}
    private Pits pits;
    private RaceConditions conditions = RaceConditions.CLEAR;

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
        ScoringSystem scoring = world.scoringFor(seriesId, year, round);   // 2.1: a race can have its own
        int reversedGrid = season.formatFor(seriesId, round).reversedGrid();
        RaceRules raceRules = world.getRules().race();
        TimingRules timing = world.getRules().timing();
        int totalLaps = world.totalLapsFor(seriesId, year, round);
        double distanceKm = (double) totalLaps * track.getLengthMetres(year) / 1000.0;
        List<Integer> stageEnds = world.stageEndLaps(seriesId, year, round);   // none in a sprint

        RaceStrategy strategy = world.strategyFor(seriesId, year, round).orElse(null);   // null without pit stops
        EventRules events = world.getRules().events();
        RaceConditions shared = world.sharedConditions(seriesId, year, round).orElse(null);   // another class has run this race
        RaceConditions weather = shared != null ? shared : weather(track.getTrackType(year), track.getRainChance() * events.rainScale(), totalLaps, events);
        double risk = events.riskFactor(weather, totalLaps);
        boolean cautious = series.hasSafetyCars() && events.cautionScale() > 0;
        this.pits = strategy == null ? null : new Pits(strategy, world.getRules().pit(), world.getRules().progression().teamCenter(), totalLaps);
        List<Car> cars = new ArrayList<>();
        for(Team team : world.activeTeamsIn(seriesId)){
            Lineup lineup = world.lineupOf(team.getId(), year, round)
                .orElseThrow(() -> new IllegalStateException("Team " + team.getId() + " has no lineup for round " + round));
            TeamRatingSnapshot teamRating = world.carRating(season, team.getId(), seriesId);   // a spec series' common car
            // Shared cars: car k's crew sits in seats (k-1)·D to k·D-1; a crew with nobody doesn't start
            int perCar = series.getDriversPerCar();
            List<Car> teamCars = new ArrayList<>();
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
                        crew.add(new Member(driverId, driverRating, world.driver(driverId).getTrackAdjustments().getAdjustment(track.getTrackType(year))));
                    }
                if(!crew.isEmpty())
                    teamCars.add(new Car(crew, perCar == 1 ? 0 : first / perCar + 1, team.getId(), teamRating.rating(), teamRating.trackAdjustments().getAdjustment(track.getTrackType(year)), teamRating));
            }
            List<List<Long>> crews = teamCars.stream().map(Car::driverIds).toList();
            List<Engineer> engineers = world.engineers().forCars(team.getId(), year, crews);
            for(int i = 0; i < teamCars.size(); i++){
                teamCars.get(i).strategy = world.engineers().strategy(engineers.get(i), crews.get(i), year);
                teamCars.get(i).reactions = world.engineers().reactions(engineers.get(i), crews.get(i), year);
            }
            cars.addAll(teamCars);
        }
        // Guest entries: one car each, with a driver from another series
        for(io.rollingstart.GuestEntry guest : world.guestEntries(seriesId, year, round)){
            TeamRatingSnapshot teamRating = world.carRating(season, guest.teamId(), seriesId);   // a guest in a spec series races the spec car
            double driverRating = season.startingDriverRating(guest.driverId())
                .orElseThrow(() -> new IllegalStateException("Driver " + guest.driverId() + " has no starting rating"));
            cars.add(new Car(List.of(new Member(guest.driverId(), driverRating, world.driver(guest.driverId()).getTrackAdjustments().getAdjustment(track.getTrackType(year)))),
                0, guest.teamId(), teamRating.rating(), teamRating.trackAdjustments().getAdjustment(track.getTrackType(year)), teamRating));
            Engineer theirs = world.engineers().ofDriver(guest.teamId(), guest.driverId(), year).orElse(null);
            cars.get(cars.size() - 1).strategy = world.engineers().strategy(theirs, List.of(guest.driverId()), year);
            cars.get(cars.size() - 1).reactions = world.engineers().reactions(theirs, List.of(guest.driverId()), year);
        }
        if(cars.isEmpty())
            throw new IllegalStateException(series.getName() + " has no drivers in round " + round);

        qualify(cars, raceRules, series.getCarsPerTeam() * series.getMaxTeams());
        if(reversedGrid > 0){   // 2.1: a sprint's top qualifiers start in reverse
            int starters = (int) cars.stream().filter(c -> c.gridPosition > 0).count();
            for(Car car : cars)
                if(car.gridPosition > 0)
                    car.gridPosition = io.rollingstart.RaceResult.gridFor(car.gridPosition, reversedGrid, starters);
        }
        List<Car> grid = cars.stream().filter(c -> c.gridPosition > 0).sorted(Comparator.comparingInt(c -> c.gridPosition)).toList();
        for(Car car : grid)
            car.gridBonus = raceRules.gridBonusPercent(car.gridPosition, grid.size());
        for(Car car : cars){
            if(car.gridPosition == 0){
                car.status = FinishStatus.DNQ;
                continue;
            }
            car.raceRoll = dice.roll(raceRules.dieSides());
            car.status = raceRules.statusFor(car.raceRoll, distanceKm, car.ratings.breakdownFactor() * risk);
        }
        boolean early = pits != null || cautious || !weather.isPlain();   // who retires when is needed before the scores
        this.conditions = weather;
        if(!stageEnds.isEmpty())
            runStages(cars, grid, stageEnds, totalLaps, raceRules, scoring, timing);
        else{
            if(early)
                drawDnfLaps(rank(grid, Comparator.comparingDouble((Car c) -> raceRules.scoreRoll(c.raceRoll) * c.effective * (1 + c.gridBonus / 100.0)).reversed()), totalLaps, timing);
        }
        if(shared == null && cautious)
            conditions = withCautions(weather, cars, track.getTrackType(year), totalLaps, track.getLengthMetres(year) / 1000.0, events);
        score(world, cars, totalLaps);

        List<Car> order = finishingOrder(cars);
        int position = 1;
        for(Car car : order)
            if(car.status.hasRacePosition())
                car.position = position++;
        awardFastestLap(order, scoring);
        for(Car car : order)
            car.points = (car.status.isClassified() ? scoring.pointsForPosition(car.position) : 0)
                + (car.gridPosition == 1 ? scoring.getPoleBonus() : 0) + (car.fastestLap ? scoring.getFastestLapBonus() : 0) + car.stagePoints
                + (car.gridPosition > 0 ? scoring.qualifyingPointsForGrid(car.gridPosition) : 0);
        assignLaps(order, totalLaps, timing, stageEnds.isEmpty() && !early);
        assignTimes(order, totalLaps, world.lapMillisFor(seriesId, track, year) * events.timeFactor(conditions, totalLaps), timing);

        List<RaceEntry> entries = order.stream().flatMap(c -> c.toEntries().stream()).toList();
        if(scoring.countsLapsLed())
            entries = withLapsLed(world.lapsLed(seriesId, entries, conditions), entries, scoring);
        return world.addRaceResult(seriesId, entries, conditions);
    }

    // 2.1: each starter's laps led and the points they bring (the disqualified forfeit those)
    private static List<RaceEntry> withLapsLed(java.util.Map<Long, Integer> led, List<RaceEntry> entries, ScoringSystem scoring){
        int most = led.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        return entries.stream().map(e -> {
            if(!led.containsKey(e.driverId()))
                return e;
            java.util.OptionalInt laps = java.util.OptionalInt.of(led.get(e.driverId()));
            int bonus = e.status() == FinishStatus.DSQ ? 0 : scoring.extraPoints(java.util.OptionalInt.empty(), laps, most);
            return e.withLapsLed(laps, e.points() + bonus);
        }).toList();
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
            car.qualifyingScore = round2(raceRules.scoreRoll(car.qualifyingRoll) * car.effective);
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

    // Highest race roll (best stint roll with pit stops) among classified cars, then highest effective rating, then a
    // draw. A holder outside the scoring system's cutoff means nobody gets it.
    private void awardFastestLap(List<Car> order, ScoringSystem scoring){
        List<Car> eligible = order.stream().filter(c -> c.status.isEligibleForFastestLap()).toList();
        if(eligible.isEmpty())
            return;
        int bestRoll = eligible.stream().mapToInt(Car::fastestLapRoll).max().getAsInt();
        double bestRating = eligible.stream().filter(c -> c.fastestLapRoll() == bestRoll).mapToDouble(c -> c.effective).max().getAsDouble();
        List<Car> contenders = eligible.stream().filter(c -> c.fastestLapRoll() == bestRoll && c.effective == bestRating).toList();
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
        drawDnfLaps(byRawScore(cars, raceRules), totalLaps, timing);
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
                scores.put(car, round2(raceRules.scoreRoll(car.stageRolls[k]) * car.effective * (1 + bonus / 100.0)));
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
        }
    }

    private static List<Car> byRawScore(List<Car> cars, RaceRules raceRules){
        return cars.stream().filter(c -> c.gridPosition > 0)
            .sorted(Comparator.comparingDouble((Car c) -> -raceRules.scoreRoll(c.raceRoll) * c.effective).thenComparingInt(c -> c.gridPosition)).toList();
    }

    // Every starter's race score, after running its stints in a race with pit stops
    private void score(World world, List<Car> cars, int totalLaps){
        RaceRules raceRules = world.getRules().race();
        for(Car car : cars)
            if(car.gridPosition > 0)
                score(car, world.getRules());
        if(conditions.isPlain())
            return;
        // Rain, safety cars: the cars that ran the whole race are worked out together
        List<Car> ran = cars.stream().filter(c -> c.gridPosition > 0 && (c.status == FinishStatus.FINISHED || c.status == FinishStatus.DSQ)).toList();
        int restarts = conditions.restarts(totalLaps).size();
        for(Car car : ran){
            List<Integer> rolls = new ArrayList<>();
            for(int i = 0; i < restarts; i++)
                rolls.add(dice.roll(raceRules.dieSides()));
            car.restartRolls = List.copyOf(rolls);
        }
        double[] scores = RaceRun.scores(world.getRules(), conditions, pits == null ? null : pits.strategy(), totalLaps, ran.stream()
            .map(c -> new RaceRun.Car(c.effective, world.wetSkill(c.driverIds()), c.gridBonus, c.ratings.tyreWear(), c.raceRoll, c.stints, c.restartRolls)).toList());
        for(int i = 0; i < scores.length; i++)
            ran.get(i).raceScore = scores[i];
    }

    private void score(Car car, Rules rules){
        RaceRules raceRules = rules.race();
        boolean ranTheRace = car.status == FinishStatus.FINISHED || car.status == FinishStatus.DSQ;
        int laps = ranTheRace ? pits == null ? 0 : pits.totalLaps() : car.laps;
        if(pits != null && car.status != FinishStatus.DNS && laps > 0)
            car.stints = conditions.isPlain() ? runStints(car, laps, raceRules) : runStintsThrough(car, laps, raceRules, rules.events());
        car.raceScore = RaceStrategy.raceScore(raceRules, pits == null ? null : pits.strategy(), car.stints, car.raceRoll, ranTheRace, car.ratings.tyreWear(), car.effective, car.gridBonus);
    }

    // The engineer picks a plan: each one's cost for this car, judged the better the better the
    // engineer. Types are raced in a random order, and stops come near the laps they should.
    private List<Stint> runStints(Car car, int laps, RaceRules raceRules){
        PitRules rules = pits.rules();
        RaceStrategy strategy = pits.strategy();
        double error = Math.max(0, (BEST_ENGINEER - car.strategy) / (BEST_ENGINEER - AVERAGE_ENGINEER));
        double usualStop = rules.stopSeconds(car.ratings.pitCrew(), pits.center());
        RaceStrategy.Plan best = null;
        double bestLoss = 0;
        for(RaceStrategy.Plan plan : strategy.plans()){
            double judged = strategy.planLoss(plan.stintsOn(), car.ratings.tyreWear(), usualStop) + (error == 0 ? 0 : error * dice.between(-rules.planNoise(), rules.planNoise()));
            if(best == null || judged < bestLoss){
                best = plan;
                bestLoss = judged;
            }
        }
        List<Integer> bag = new ArrayList<>();
        for(int t = 0; t < best.stintsOn().length; t++)
            for(int n = 0; n < best.stintsOn()[t]; n++)
                bag.add(t);
        List<Stint> stints = new ArrayList<>();
        int total = pits.totalLaps(), from = 0;
        double ideal = 0;
        for(int left = bag.size(); left > 0; left--){
            int tyre = bag.remove(left == 1 ? 0 : dice.draw(left));
            double share = strategy.idealShare(tyre, best.stintsOn());
            ideal += share;
            int end = total;
            if(left > 1){   // at least a lap for this stint and each one after it
                double spread = error * rules.stopSpread() * share;
                end = (int) Math.round(total * (ideal + (spread == 0 ? 0 : dice.between(-spread, spread))));
                end = Math.max(from + 1, Math.min(total - (left - 1), end));
            }
            boolean last = end >= laps;   // a car that retires does so on its way, before any stop
            int roll = dice.roll(raceRules.dieSides());
            stints.add(new Stint(tyre, Math.min(end, laps) - from, roll, last ? 0 : stopMillis(car, rules)));
            if(last)
                break;
            from = end;
        }
        return List.copyOf(stints);
    }

    // Stints in a race with rain or safety cars, decided lap by lap with only what's known so far.
    // Planned stops come when they're due; a safety car is a cheap chance to stop, if
    // that's the quicker way home, and rain coming or going needs other tyres. The better an engineer's
    // reactions, the likelier they take the chance and the sooner they change. A red flag is a
    // free change for everyone.
    private List<Stint> runStintsThrough(Car car, int laps, RaceRules raceRules, EventRules events){
        PitRules rules = pits.rules();
        RaceStrategy strategy = pits.strategy();
        int total = pits.totalLaps();
        double error = Math.max(0, (BEST_ENGINEER - car.strategy) / (BEST_ENGINEER - AVERAGE_ENGINEER));
        double slowness = Math.max(0, (BEST_ENGINEER - car.reactions) / (BEST_ENGINEER - AVERAGE_ENGINEER));
        double usualStop = rules.stopSeconds(car.ratings.pitCrew(), pits.center());
        double saved = (1 - events.cautionStop()) * rules.laneSeconds();   // by stopping behind the safety car
        java.util.Map<Integer, Double> views = new java.util.HashMap<>();   // one view of each tyre for the whole race
        java.util.function.IntToDoubleFunction noise = t -> error == 0 ? 0 : views.computeIfAbsent(t, k -> error * dice.between(-rules.planNoise(), rules.planNoise()));
        List<Stint> stints = new ArrayList<>();
        int from = 0, changeAt = -1;
        RaceConditions.Sky noticed = conditions.skyOn(1);
        RaceStrategy.Choice choice = strategy.choose(total, noticed.ordinal(), car.ratings.tyreWear(), usualStop, noise, strategy.startOfRule());
        java.util.Set<io.rollingstart.TyreSupply.Kind> used = strategy.ruleAfter(strategy.startOfRule(), choice.tyre());   // null: nothing more to use
        int due = due(choice, total, error, rules, used != null);
        for(int lap = 1; lap < laps; lap++){
            int now = lap, left = total - lap;
            RaceConditions.Sky sky = conditions.skyOn(lap);
            RaceConditions.Caution caution = conditions.cautions().stream().filter(c -> c.covers(now)).findFirst().orElse(null);
            boolean red = caution != null && caution.red();
            if(sky != noticed){
                noticed = sky;
                changeAt = lap + (int) Math.round(slowness * dice.between(0, 2));
            }
            boolean wrong = strategy.wetness(choice.tyre()) != sky.ordinal();
            boolean worthIt = wrong && events.wrongTyre(strategy.wetness(choice.tyre()), sky) * left * strategy.lapSeconds() > usualStop;
            boolean stop = lap - from >= due || (worthIt && lap >= changeAt);
            if(!stop && caution != null && lap == caution.from())
                stop = (worthIt || (!red && strategy.betterNow(choice.tyre(), lap - from, due - (lap - from), left, sky.ordinal(), car.ratings.tyreWear(), usualStop - saved, usualStop, used))) && dice.chance(Math.max(0, Math.min(1, 1 - 0.45 * slowness)));
            if(!stop && !red)
                continue;
            int millis = red ? 0 : stopMillis(car, rules, caution == null ? 0 : saved);
            stints.add(new Stint(choice.tyre(), lap - from, dice.roll(raceRules.dieSides()), millis));
            from = lap;
            choice = strategy.choose(left, conditions.skyOn(lap).ordinal(), car.ratings.tyreWear(), usualStop, noise, used);
            used = strategy.ruleAfter(used, choice.tyre());
            due = due(choice, left, error, rules, used != null);
        }
        stints.add(new Stint(choice.tyre(), laps - from, dice.roll(raceRules.dieSides()), 0));
        return List.copyOf(stints);
    }

    // How long to run the tyres chosen, give or take; to the flag if they'll last, unless
    // another kind still has to be used
    private int due(RaceStrategy.Choice choice, int left, double error, PitRules rules, boolean mustStop){
        if(mustStop && left > 1)
            return Math.min(left - 1, due(new RaceStrategy.Choice(choice.tyre(), Math.min(left - 1, choice.laps()), choice.cost()), left, error, rules, false));
        if(choice.laps() >= left)
            return Integer.MAX_VALUE;
        double spread = error * rules.stopSpread();
        return Math.max(1, (int) Math.round(choice.laps() * (1 + (spread == 0 ? 0 : dice.between(-spread, spread)))));
    }

    // The day's weather: ovals wait for a dry track
    private RaceConditions weather(TrackType type, double rainChance, int totalLaps, EventRules events){
        if(!(rainChance > 0) || !dice.chance(Math.min(1, rainChance)))
            return RaceConditions.CLEAR;
        if(type == TrackType.OVAL)
            return new RaceConditions(List.of(), true, List.of());
        RaceConditions.Sky dry = RaceConditions.Sky.DRY, damp = RaceConditions.Sky.DAMP, wet = RaceConditions.Sky.WET;
        RaceConditions.Sky rain = dice.chance(events.heavyRain()) ? wet : damp;
        double kind = dice.fraction();
        List<RaceConditions.Spell> spells = new ArrayList<>();
        int change = totalLaps < 4 ? 1 : 1 + (int) Math.round(totalLaps * dice.between(0.15, 0.85));
        if(change <= 1 || change > totalLaps || kind < events.rainAllRace())
            spells.add(new RaceConditions.Spell(1, rain));
        else if(kind < events.rainAllRace() + events.rainArrives()){
            spells.add(new RaceConditions.Spell(1, dry));
            spells.add(new RaceConditions.Spell(change, rain));
        }
        else{   // a wet track is damp for a while before it's dry
            spells.add(new RaceConditions.Spell(1, rain));
            int drying = rain == wet ? Math.max(1, totalLaps / 8) : 0;
            if(drying > 0)
                spells.add(new RaceConditions.Spell(change, damp));
            if(change + drying <= totalLaps)
                spells.add(new RaceConditions.Spell(change + drying, dry));
        }
        return new RaceConditions(spells, false, List.of());
    }

    // Safety cars and red flags: from cars stopping on track, more of them on ovals once one has
    // been out, and from heavy rain
    private RaceConditions withCautions(RaceConditions weather, List<Car> cars, TrackType type, int totalLaps, double lapKm, EventRules events){
        if(totalLaps < events.minLaps())
            return weather;
        double chance = events.cautionScale() * switch(type){
            case ROAD -> events.roadCaution();
            case OVAL -> events.ovalCaution();
            case STREET -> events.streetCaution();
        };
        record Trouble(int lap, Long driver, boolean storm){}
        List<Trouble> troubles = new ArrayList<>();
        for(Car car : cars)
            if((car.status == FinishStatus.DNF_CLASSIFIED || car.status == FinishStatus.DNF_NOT_CLASSIFIED)
                    && dice.chance(Math.min(1, chance * (weather.skyOn(car.laps + 1) == RaceConditions.Sky.DRY ? 1 : events.wetCaution()))))
                troubles.add(new Trouble(car.laps + 1, car.crew.get(0).driverId(), false));
        for(RaceConditions.Spell s : weather.weather())
            if(s.sky() == RaceConditions.Sky.WET && events.stormStop() > 0 && dice.chance(events.stormStop()))
                troubles.add(new Trouble(Math.min(totalLaps, s.fromLap() + dice.roll(5)), null, true));
        troubles.sort(Comparator.comparingInt(Trouble::lap));
        List<RaceConditions.Caution> cautions = new ArrayList<>();
        int next = 0, last = 0;
        Trouble again = null;
        while(next < troubles.size() || again != null){
            Trouble t = again != null && (next >= troubles.size() || again.lap() < troubles.get(next).lap()) ? again : troubles.get(next);
            if(t == again)
                again = null;
            else
                next++;
            if(t.lap() <= last + 1 || t.lap() > totalLaps)
                continue;   // the safety car is already out
            boolean red = t.storm() || (events.redFlag() > 0 && dice.chance(events.redFlag()));
            int laps = red ? 1 : Math.max(2, Math.min(8, (int) Math.round(events.cautionKm() / lapKm) + dice.roll(3) - 2));
            last = Math.min(totalLaps, t.lap() + laps - 1);
            cautions.add(new RaceConditions.Caution(t.lap(), last, red, t.driver()));
            if(type == TrackType.OVAL && events.ovalFollowUp() > 0 && dice.chance(events.ovalFollowUp()))
                again = new Trouble(last + 1 + dice.roll(Math.max(2, totalLaps / 8)), null, false);
        }
        return new RaceConditions(weather.weather(), weather.rainDelayed(), cautions);
    }

    private int stopMillis(Car car, PitRules rules){
        return stopMillis(car, rules, 0);
    }
    private int stopMillis(Car car, PitRules rules, double saved){
        double seconds = rules.stopSeconds(car.ratings.pitCrew(), pits.center()) - saved + dice.between(-rules.stopVariation(), rules.stopVariation());
        double slow = rules.slowStopChance(car.ratings.pitCrew(), pits.center());
        if(slow > 0 && dice.chance(slow))
            seconds += dice.between(rules.slowStopMin(), rules.slowStopMax());
        return (int) Math.max(1, Math.round(seconds * 10)) * 100;   // to the tenth, which also keeps saves smaller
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
        final TeamRatingSnapshot ratings;   // 2.0: for the DNF odds, tyre wear and pit crew
        List<Stint> stints = List.of();
        List<Integer> restartRolls = List.of();
        double strategy = AVERAGE_ENGINEER, reactions = AVERAGE_ENGINEER;   // the engineer's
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

        List<Long> driverIds(){
            return crew.stream().map(Member::driverId).toList();
        }

        int fastestLapRoll(){
            return Stint.bestRoll(stints, raceRoll);
        }

        // Effective rating: the crew's average rating with their adjustments, plus the team's
        Car(List<Member> crew, int car, long teamId, double teamRating, double teamAdjustment, TeamRatingSnapshot ratings){
            this.ratings = ratings;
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
                java.util.Arrays.stream(stageRolls).boxed().toList(), java.util.Arrays.stream(stagePositions).boxed().toList(), stagePoints, car, stints, restartRolls);
        }
    }
}
