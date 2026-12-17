package io.rollingstart.engine;

import io.rollingstart.CarParts;
import io.rollingstart.DiceRoller;
import io.rollingstart.Distances;
import io.rollingstart.Organization;
import io.rollingstart.Ownership;
import io.rollingstart.PlayoffFormat;
import io.rollingstart.Powertrain;
import io.rollingstart.Proposal;
import io.rollingstart.Proposal.Applicant;
import io.rollingstart.Proposal.Ballot;
import io.rollingstart.Proposal.Idea;
import io.rollingstart.Proposal.Kind;
import io.rollingstart.Proposal.Status;
import io.rollingstart.RaceLength;
import io.rollingstart.ScoringSystem;
import io.rollingstart.Season;
import io.rollingstart.Series;
import io.rollingstart.StaffArea;
import io.rollingstart.Team;
import io.rollingstart.Track;
import io.rollingstart.TrackType;
import io.rollingstart.TyreSupply;
import io.rollingstart.VoteRules;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.ToDoubleFunction;

// 2.0, Organization mode: the votes in offseason step 4. One vote for each team that raced in the
// series last season (with its classes, for what they share). Computer owners propose what helps
// them and could pass, and vote for what helps their own teams, a little unpredictably. Votes the
// player has no say in, or leaves to their staff, are held at once; the others as they decide.
// Rule changes take effect straight away, for the coming season; calendars in step 5.
public final class VoteEngine {
    public enum Mood { LIKELY_YES, UNSURE, LIKELY_NO }
    public record Guess(long organizationId, int votes, Mood mood){}

    private static final int IDEAS = 8;          // how many ideas a computer owner weighs up
    private static final double OWN_IDEA = 0.1;  // the least a computer owner must gain to propose something
    private static final int LONGEST_MINUTES = 24 * 60, SHORTEST_MINUTES = 15, LONGEST_METRES = 1_000_000, SHORTEST_METRES = 30_000, MOST_LAPS = 500, FEWEST_LAPS = 3;
    private static final int STAGES = 3, MOST_CARS = 4;
    private static final double TASTE = 0.4;     // how much an owner can like or dislike a track
    private static final String NEW_SUPPLIER = null;

    private final DiceRoller dice;
    private final NameGenerator names;

    public VoteEngine(DiceRoller dice, NameGenerator names){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
        this.names = Objects.requireNonNull(names, "Name generator must not be null");
    }

    // ---------------------------------------------------------------- the offseason

    // Once each offseason, after cuts and folds: teams apply to join and computer owners make their proposals
    public void open(World world){
        if(world.player().isEmpty() || world.offseasonStep() != 4 || world.newTeamsPlanned() || world.votes().isOpened())
            return;
        world.votes().open();
        new SeriesGenerator(dice, names).maybeStart(world);
        for(Series series : world.allSeries()){
            applications(world, series);
            if(!series.isClass())
                calendarIdeas(world, series);
            regulationIdeas(world, series);
        }
        for(Proposal p : openVotes(world))
            if(!waitsForPlayer(world, p))
                hold(world, p, null);
    }

    // The player has voted on everything they want to; their staff vote on the rest
    public void close(World world){
        for(Proposal p : openVotes(world))
            hold(world, p, null);
    }

    // Whether a vote waits for the player: they have a team there and vote themselves
    public static boolean waitsForPlayer(World world, Proposal p){
        return p.isOpen() && world.playerOrganization().filter(o -> world.playerRuns(StaffArea.VOTES, o.getId()) && votesOf(world, p.seriesId(), p.idea().kind()).containsKey(o.getId())).isPresent();
    }

    public static List<Proposal> openVotes(World world){
        return world.votes().isOpened() ? world.votes().of(world.upcomingYear()).stream().filter(Proposal::isOpen).toList() : List.of();
    }

    // ---------------------------------------------------------------- the player

    public Proposal cast(World world, long proposalId, boolean yes){
        Proposal p = world.votes().proposal(proposalId);
        if(!waitsForPlayer(world, p))
            throw new IllegalStateException(p.isOpen() ? "You don't have a vote on this" : "That vote is over");
        return hold(world, p, yes);
    }

    // Why the player can't propose anything in a series; empty when they can
    public static Optional<String> whyNotPropose(World world, long seriesId){
        Organization own = world.playerOrganization().orElse(null);
        if(own == null)
            return Optional.of("You don't own an organization");
        if(!world.votes().isOpened() || world.offseasonStep() != 4 || world.newTeamsPlanned())
            return Optional.of("Votes are held in the offseason, before new teams join");
        if(!votesOf(world, seriesId, Kind.SHAKE_UP).containsKey(own.getId()))
            return Optional.of("Only teams that raced in the " + world.series(seriesId).getName() + " last season can propose something");
        if(world.votes().of(world.upcomingYear()).stream().anyMatch(p -> p.seriesId() == seriesId && p.idea().kind() != Kind.NEW_TEAM && Objects.equals(p.organizationId(), own.getId())))
            return Optional.of("You've made this year's proposal for the " + world.series(seriesId).getName());
        return Optional.empty();
    }

    public Proposal propose(World world, long seriesId, Idea idea){
        Optional<String> why = whyNotPropose(world, seriesId);
        if(why.isPresent())
            throw new IllegalStateException(why.get());
        if(idea.kind() == Kind.NEW_TEAM)
            throw new IllegalArgumentException("Teams apply to join when they're founded");
        Series target = world.series(seriesId);
        if(!possible(world, target, idea) || taken(world, target, idea))
            throw new IllegalArgumentException("That can't be proposed now");
        return hold(world, world.votes().propose(seriesId, idea, world.playerOrganization().get().getId(), text(world, target, idea), null), true);
    }

    // The player's further teams need the same vote as everyone else's, unless the series is short of teams.
    // Returns the vote, passed or not; empty when none was needed (the team is founded either way it passes).
    public Optional<Proposal> applyToJoin(World world, long seriesId, Applicant applicant){
        Optional<String> why = whyNotJoin(world, seriesId);
        if(why.isPresent())
            throw new IllegalStateException(why.get());
        if(!needsVote(world, seriesId)){
            join(world, seriesId, applicant);
            return Optional.empty();
        }
        Proposal p = world.votes().propose(seriesId, Idea.of(Kind.NEW_TEAM), applicant.organizationId(), text(applicant), applicant);
        return Optional.of(hold(world, p, true));
    }
    public static boolean needsVote(World world, long seriesId){
        return world.votes().isOpened() && !votesOf(world, seriesId, Kind.NEW_TEAM).isEmpty() && world.activeTeamsIn(seriesId).size() >= world.series(seriesId).getMinTeams();
    }
    public static Optional<String> whyNotJoin(World world, long seriesId){
        Series series = world.series(seriesId);
        if(world.activeTeamsIn(seriesId).size() >= series.getMaxTeams())
            return Optional.of(series.getName() + " is full");
        long own = world.requirePlayer().getOwnerId();
        if(world.votes().isOpened() && world.votes().of(world.upcomingYear()).stream().anyMatch(p -> p.seriesId() == seriesId && p.idea().kind() == Kind.NEW_TEAM && p.status() == Status.FAILED
                && p.organizationId() != null && world.owners().currentOf(p.organizationId()).filter(o -> o.ownerId() == own).isPresent()))
            return Optional.of("The " + series.getName() + "'s teams have turned you down this year");
        return Optional.empty();
    }

    // What the player could propose for a series now. Calendar ideas are all its races and every track that suits it.
    public static List<Idea> regulations(World world, long seriesId){
        Series series = world.series(seriesId);
        List<Idea> ideas = new ArrayList<>();
        for(Kind kind : Kind.values())
            if(kind.isRegulation() && kind != Kind.OTHER_POINTS && kind != Kind.TYRES)
                ideas.add(Idea.of(kind));
        Set<Long> systems = new LinkedHashSet<>();
        world.allSeries().forEach(s -> systems.add(s.getScoringSystemId()));
        systems.forEach(s -> ideas.add(new Idea(Kind.OTHER_POINTS, null, s, null)));
        TyreEngine.suppliers(world).forEach(t -> ideas.add(new Idea(Kind.TYRES, null, null, t.supplier())));
        ideas.add(new Idea(Kind.TYRES, null, null, NEW_SUPPLIER));
        return ideas.stream().filter(i -> possible(world, series, i) && !taken(world, series, i)).toList();
    }
    public static List<Track> newTracks(World world, long seriesId){
        SeasonCalendars calendars = SeasonCalendars.of(world);
        return world.tracks().stream().filter(t -> !calendars.has(seriesId, t.getId()) && world.discipline(seriesId).racesAt(t.getDiscipline())
            && !taken(world, world.series(seriesId), new Idea(Kind.ADD_RACE, t.getId(), null, null))).toList();
    }
    public static boolean mayPropose(World world, long seriesId, Idea idea){
        return possible(world, world.series(seriesId), idea) && !taken(world, world.series(seriesId), idea);
    }

    // ---------------------------------------------------------------- computer owners' ideas

    private void applications(World world, Series series){
        int active = world.activeTeamsIn(series.getId()).size(), applied = 0;
        if(active < series.getMinTeams())
            return;   // joins without a vote, from the plan for new teams
        var rules = world.getRules().universe();
        for(int open = active; open < series.getMaxTeams() && applied < rules.maxExpansionsPerSeries(); open++)
            if(dice.chance(rules.expansionChance())){
                Applicant applicant = applicant(world, series);
                world.votes().propose(series.getId(), Idea.of(Kind.NEW_TEAM), null, text(applicant), applicant);
                applied++;
            }
    }
    // 2.1: sometimes an existing organization, under one of its teams' names (TeamGenerator.newTeamDetails)
    private Applicant applicant(World world, Series series){
        Set<String> waiting = new LinkedHashSet<>();
        Set<Long> busy = new java.util.HashSet<>();
        world.votes().of(world.upcomingYear()).stream().filter(p -> p.applicant() != null).forEach(p -> {
            waiting.add(p.applicant().name());
            if(p.applicant().organizationId() != null)
                busy.add(p.applicant().organizationId());
        });
        TeamGenerator teams = new TeamGenerator(dice);
        TeamGenerator.TeamDetails details = teams.newTeamDetails(world, series.getId(), names, busy);
        for(int tries = 0; tries < 20 && details.organizationId().isEmpty() && waiting.contains(details.name()); tries++)
            details = teams.randomDetails(world, names);
        return new Applicant(details.name(), details.nationality(), details.organizationId().orElse(null), details.newOrganizationName());
    }

    private void calendarIdeas(World world, Series series){
        VoteRules rules = world.getRules().votes();
        for(int i = 0; i < rules.calendarTries(); i++)
            if(dice.chance(rules.calendarChance()))
                suggest(world, series, calendarSample(world, series));
    }
    private List<Idea> calendarSample(World world, Series series){
        List<SeasonCalendars.Race> races = SeasonCalendars.of(world).races(series.getId()).stream().filter(r -> !r.isSpecial()).toList();
        List<Track> tracks = newTracks(world, series.getId());
        List<Idea> sample = new ArrayList<>();
        for(int i = 0; i < IDEAS; i++){
            Kind kind = List.of(Kind.ADD_RACE, Kind.DROP_RACE, Kind.SWAP_RACE, Kind.SWAP_RACE).get(dice.draw(4));
            if(kind != Kind.ADD_RACE && races.isEmpty() || kind != Kind.DROP_RACE && tracks.isEmpty())
                continue;
            sample.add(switch(kind){
                case ADD_RACE -> new Idea(kind, tracks.get(dice.draw(tracks.size())).getId(), null, null);
                case DROP_RACE -> new Idea(kind, races.get(dice.draw(races.size())).trackId(), null, null);
                default -> new Idea(kind, races.get(dice.draw(races.size())).trackId(), tracks.get(dice.draw(tracks.size())).getId(), null);
            });
        }
        return sample;
    }
    private void regulationIdeas(World world, Series series){
        if(!dice.chance(world.getRules().votes().regulationChance()))
            return;
        List<Idea> all = new ArrayList<>(regulations(world, series.getId())), sample = new ArrayList<>();
        while(!all.isEmpty() && sample.size() < IDEAS)
            sample.add(all.remove(dice.draw(all.size())));
        suggest(world, series, sample);
    }

    // A random computer owner there picks the idea that helps them and has the most support
    private void suggest(World world, Series series, List<Idea> sample){
        List<Long> owners = votesOf(world, series.getId(), Kind.SHAKE_UP).keySet().stream().filter(o -> !world.isPlayers(o)).toList();
        if(owners.isEmpty())
            return;
        long owner = owners.get(dice.draw(owners.size()));
        Idea best = null;
        double support = -1;
        for(Idea idea : sample){
            if(!possible(world, series, idea) || taken(world, series, idea) || interest(world, owner, series, idea, null) < OWN_IDEA)
                continue;
            double expected = expected(world, series, idea, owner);
            if(expected > support){
                support = expected;
                best = idea;
            }
        }
        if(best != null)
            world.votes().propose(series.getId(), best, owner, text(world, series, best), null);
    }
    private static double expected(World world, Series series, Idea idea, long proposer){
        double wobble = world.getRules().votes().wobble(), yes = 0, all = 0;
        for(var voter : votesOf(world, series.getId(), idea.kind()).entrySet()){
            double chance = voter.getKey() == proposer ? 1 : Math.max(0, Math.min(1, (interest(world, voter.getKey(), series, idea, null) + wobble) / (2 * wobble)));
            yes += chance * voter.getValue();
            all += voter.getValue();
        }
        return all == 0 ? 0 : yes / all;
    }

    // ---------------------------------------------------------------- voting

    // Each organization's votes: one for every team that raced last season in the series, or in its
    // classes too when the idea changes them all
    public static Map<Long, Integer> votesOf(World world, long seriesId, Kind kind){
        Map<Long, Integer> votes = new LinkedHashMap<>();
        for(Team t : voters(world, world.series(seriesId), kind))
            votes.merge(t.getOrganizationId(), 1, Integer::sum);
        return votes;
    }
    private static List<Team> voters(World world, Series series, Kind kind){
        List<Series> affected = series.isClass() || !shared(kind) ? List.of(series) : world.classGroup(series.getId());
        return affected.stream().flatMap(s -> raced(world, s.getId()).stream()).toList();
    }
    private static List<Team> raced(World world, long seriesId){
        return world.activeTeamsIn(seriesId).stream().filter(t -> t.getFirstSeason() < world.upcomingYear()).toList();
    }
    // What a series' classes follow it in
    private static boolean shared(Kind kind){
        return switch(kind){
            case NEW_TEAM, MORE_CARS, FEWER_CARS, SAME_CARS, OWN_CARS, ELECTRIC, COMBUSTION, SHAKE_UP -> false;
            default -> true;
        };
    }

    // Votes needed to pass: more than half, or the regulations' share
    public static int needed(World world, Kind kind, int votes){
        return kind.isRegulation() ? (int) Math.ceil(votes * world.getRules().votes().regulationsNeed() - 1e-9) : votes / 2 + 1;
    }

    // What the player can tell beforehand about the others
    public static List<Guess> guesses(World world, long seriesId, Idea idea, Applicant applicant, Long proposer){
        Series series = world.series(seriesId);
        double unsure = world.getRules().votes().unsure();
        List<Guess> guesses = new ArrayList<>();
        votesOf(world, seriesId, idea.kind()).forEach((organization, votes) -> {
            if(world.isPlayers(organization))
                return;
            double interest = organization.equals(proposer) ? 1 : interest(world, organization, series, idea, applicant);
            guesses.add(new Guess(organization, votes, interest > unsure ? Mood.LIKELY_YES : interest < -unsure ? Mood.LIKELY_NO : Mood.UNSURE));
        });
        return guesses;
    }

    // playerVote: null when the player's staff vote for them
    private Proposal hold(World world, Proposal p, Boolean playerVote){
        Series series = world.series(p.seriesId());
        if(!possible(world, series, p.idea()))
            return world.votes().decide(p.id(), Status.DROPPED, 0, 0, 0, List.of(), null);
        double wobble = world.getRules().votes().wobble();
        List<Ballot> ballots = new ArrayList<>();
        int yes = 0, all = 0;
        for(var voter : votesOf(world, p.seriesId(), p.idea().kind()).entrySet()){
            long organization = voter.getKey();
            boolean forIt = playerVote != null && world.isPlayers(organization) ? playerVote
                : Objects.equals(p.organizationId(), organization) || interest(world, organization, series, p.idea(), p.applicant()) + dice.between(-wobble, wobble) > 0;
            ballots.add(new Ballot(organization, world.owners().currentOf(organization).map(Ownership::ownerId).orElse(null), voter.getValue(), forIt));
            all += voter.getValue();
            if(forIt)
                yes += voter.getValue();
        }
        int needed = needed(world, p.idea().kind(), all);
        boolean passed = all > 0 && yes >= needed;
        Long team = passed ? apply(world, series, p) : null;
        return world.votes().decide(p.id(), passed ? Status.PASSED : Status.FAILED, yes, all, needed, ballots, team);
    }

    // ---------------------------------------------------------------- what helps whom

    // How much an idea helps an organization's teams there, from about -1 to 1
    static double interest(World world, long organizationId, Series series, Idea idea, Applicant applicant){
        List<Team> all = voters(world, series, idea.kind());
        return all.stream().filter(t -> t.getOrganizationId() == organizationId)
            .mapToDouble(t -> interest(world, t, series, idea, applicant)).average().orElse(0);
    }
    private static double interest(World world, Team team, Series series, Idea idea, Applicant applicant){
        Series own = world.series(team.getSeriesId());
        List<Team> rivals = raced(world, own.getId());
        double place = place(world, team), poor = poor(world, team), car = standing(team, rivals, Team::getRating);
        return switch(idea.kind()){
            case NEW_TEAM -> 0.5 + 0.15 * poor - 0.1 * place - 0.4 * world.activeTeamsIn(own.getId()).size() / own.getMaxTeams() + owner(world, team, own, applicant);
            case ADD_RACE -> suits(world, team, rivals, idea.trackId()) + 0.05 - 2 * drift(world, series);
            case DROP_RACE -> 2 * drift(world, series) - suits(world, team, rivals, idea.trackId());
            case SWAP_RACE -> suits(world, team, rivals, idea.otherId()) - suits(world, team, rivals, idea.trackId());
            case LONGER_RACES -> 0.4 * reliable(team, rivals) - 0.05;
            case SHORTER_RACES -> -0.4 * reliable(team, rivals) - 0.05;
            case STAGES -> 0.3 * place;
            case NO_STAGES -> 0.05 - 0.3 * place;
            case PLAYOFFS -> 0.05 - 0.5 * place;
            case NO_PLAYOFFS -> 0.5 * place;
            case MORE_FOR_WINNING, CLOSER_POINTS, OTHER_POINTS -> {
                double now = steepness(world.scoringSystem(series.getScoringSystemId()).getRacePoints()), next = steepness(newPoints(world, series, idea));
                yield 0.5 * place * Math.max(-1, Math.min(1, (next - now) / 0.3));
            }
            case MORE_CARS -> -0.5 * poor - 0.25;
            case FEWER_CARS -> 0.5 * poor + 0.1;
            case SAME_CARS -> 0.3 * poor - 0.7 * car;
            case OWN_CARS -> 0.6 * car - 0.4 * poor;
            case ELECTRIC, COMBUSTION -> -0.1 - 0.3 * poor - 0.5 * power(world, team, rivals);
            case TYRES -> 0.05 - 0.25 * place;
            case SHAKE_UP -> 0.1 - 0.8 * car;
        };
    }
    // Owners keep an eye on anyone with several teams there already; their own new team is always welcome
    private static double owner(World world, Team team, Series series, Applicant applicant){
        if(applicant == null || applicant.organizationId() == null)
            return 0;
        if(applicant.organizationId() == team.getOrganizationId())
            return 2;
        return -0.2 * world.activeTeamsIn(series.getId()).stream().filter(t -> t.getOrganizationId() == applicant.organizationId()).count();
    }

    // 1 for the best of these teams by a measure, -1 for the worst, around 0 for an average one
    private static double standing(Team team, List<Team> rivals, ToDoubleFunction<Team> measure){
        double mean = rivals.stream().mapToDouble(measure).average().orElse(0);
        double spread = Math.sqrt(rivals.stream().mapToDouble(t -> Math.pow(measure.applyAsDouble(t) - mean, 2)).average().orElse(0));
        return spread < 1e-6 ? 0 : clamp((measure.applyAsDouble(team) - mean) / (1.5 * spread));
    }
    private static double reliable(Team team, List<Team> rivals){
        return standing(team, rivals, t -> t.getCarParts().reliability());
    }
    private static double power(World world, Team team, List<Team> rivals){
        double center = world.getRules().progression().teamCenter();
        return standing(team, rivals, t -> t.getPowertrainId().map(id -> world.powertrain(id).getPerformance()).orElse(center));
    }
    // 1 for last season's champions, -1 for the last team
    private static double place(World world, Team team){
        Season last = world.currentSeason().orElseThrow();
        var table = last.finalStandings(team.getSeriesId());
        int position = table.map(t -> t.teamPosition(team.getId())).orElse(0), teams = table.map(t -> t.teams().size()).orElse(0);
        return position < 1 || teams < 2 ? 0 : 1 - 2.0 * (position - 1) / (teams - 1);
    }
    // 1 with nothing in the bank, -1 with two seasons' worth or more
    private static double poor(World world, Team team){
        Organization o = world.organization(team.getOrganizationId());
        long threshold = world.organizationDebtThreshold(o.getId());
        return threshold == 0 ? 0 : clamp(1 - (double) o.getBalance() / threshold);
    }
    // Whether a team's car and drivers are better at a track than its rivals'. Everyone likes a race at
    // home, and owners have tracks they like and don't.
    private static double suits(World world, Team team, List<Team> rivals, long trackId){
        Track track = world.track(trackId);
        TrackType type = track.getTrackType();
        double mean = rivals.stream().mapToDouble(t -> strength(world, t, type)).average().orElse(0);
        return 0.6 * clamp((strength(world, team, type) - mean) / 0.15) + (track.getCountry() == team.getNationality() ? 0.4 : 0) + taste(team.getOrganizationId(), trackId);
    }
    private static double taste(long organizationId, long trackId){
        return TASTE * (2 * new java.util.SplittableRandom(organizationId * 1_000_003L + trackId).nextDouble() - 1);
    }
    private static double strength(World world, Team team, TrackType type){
        double car = world.series(team.getSeriesId()).getSpecShare().orElse(1.0) * team.getTrackAdjustments().getAdjustment(type);
        int last = world.upcomingYear() - 1;
        return car + world.raceDriversOf(team.getId(), last, world.season(last).roundCount()).stream().mapToDouble(d -> world.driver(d).getTrackAdjustments().getAdjustment(type)).average().orElse(0);
    }
    // How much longer a calendar is than when its teams started voting: 0.2 for a fifth longer
    private static double drift(World world, Series series){
        int now = SeasonCalendars.of(world).races(series.getId()).size(), since = world.votes().proposals().isEmpty() ? world.upcomingYear() - 1 : world.votes().proposals().get(0).season() - 1;
        int first = world.seasons().stream().filter(s -> s.getYear() >= since && s.getCalendars().containsKey(series.getId())).findFirst().map(s -> s.getCalendars().get(series.getId()).size()).orElse(now);
        return first == 0 ? 0 : (double) (now - first) / first;
    }
    // How much more winning is worth than an ordinary points finish
    private static double steepness(List<Integer> points){
        double mean = points.stream().filter(p -> p > 0).mapToInt(p -> p).average().orElse(1);
        return points.get(0) / mean - 1;
    }
    private static double clamp(double v){
        return Math.max(-1, Math.min(1, v));
    }

    // ---------------------------------------------------------------- what can be changed

    // One regulation of a kind a year, and one change to any one race
    private static boolean taken(World world, Series series, Idea idea){
        for(Proposal p : world.votes().isOpened() ? world.votes().of(world.upcomingYear()) : List.<Proposal>of()){
            if(p.seriesId() != series.getId())
                continue;
            if(idea.kind().isRegulation() && p.idea().kind().group() == idea.kind().group())
                return true;
            if(idea.kind().isCalendar() && p.idea().kind().isCalendar()){
                Set<Long> tracks = new LinkedHashSet<>(java.util.Arrays.asList(idea.trackId(), idea.otherId()));
                tracks.remove(null);
                if(tracks.contains(p.idea().trackId()) || tracks.contains(p.idea().otherId()))
                    return true;
            }
        }
        return false;
    }

    static boolean possible(World world, Series series, Idea idea){
        if(series.isClass() && shared(idea.kind()))
            return false;   // its series decides
        VoteRules rules = world.getRules().votes();
        int races = idea.kind().isCalendar() || idea.kind() == Kind.PLAYOFFS ? SeasonCalendars.of(world).races(series.getId()).size() : 0;
        return switch(idea.kind()){
            case NEW_TEAM -> world.activeTeamsIn(series.getId()).size() < series.getMaxTeams();
            case ADD_RACE -> races > 0 && races < rules.mostRaces() && fits(world, series, idea.trackId());
            case DROP_RACE -> races > Math.max(rules.fewestRaces(), series.getPlayoffs().map(p -> p.totalRaces() + 2).orElse(0)) && races(world, series, idea.trackId());
            case SWAP_RACE -> races(world, series, idea.trackId()) && fits(world, series, idea.otherId());
            case LONGER_RACES, SHORTER_RACES -> !newLength(series, idea.kind()).equals(series.getRaceLength());
            case STAGES -> series.getStages() == 1;
            case NO_STAGES -> series.getStages() > 1;
            case PLAYOFFS -> series.getPlayoffs().isEmpty() && world.classGroup(series.getId()).size() == 1 && drivers(world, series) >= 8 && races >= 8;
            case NO_PLAYOFFS -> series.getPlayoffs().isPresent();
            case MORE_FOR_WINNING, CLOSER_POINTS, OTHER_POINTS -> {
                if(idea.kind() == Kind.OTHER_POINTS && (idea.otherId() == null || world.scoringSystems().stream().noneMatch(s -> s.getId() == idea.otherId())
                        || series.getStages() > 1 && world.scoringSystem(idea.otherId()).getStagePoints().isEmpty()))
                    yield false;
                List<Integer> now = world.scoringSystem(series.getScoringSystemId()).getRacePoints(), next = newPoints(world, series, idea);
                yield !next.equals(now) && (idea.kind() != Kind.MORE_FOR_WINNING || now.size() > 1 && next.get(0) <= 2 * now.get(1));
            }
            case MORE_CARS -> series.getCarsPerTeam() < MOST_CARS;
            case FEWER_CARS -> series.getCarsPerTeam() > 1 && series.getPlayoffs().map(p -> p.qualifiers() < drivers(world, series) - world.activeTeamsIn(series.getId()).size() * series.getDriversPerCar()).orElse(true);
            case SAME_CARS -> !series.isSpec();
            case OWN_CARS -> series.isSpec() && !series.isSpecLocked();
            case ELECTRIC -> !series.isSpec() && !series.isElectric();
            case COMBUSTION -> !series.isSpec() && series.isElectric();
            case TYRES -> series.getTyres().filter(t -> !t.supplier().equals(idea.supplier())).isPresent()
                && (idea.supplier() == null || TyreEngine.suppliers(world).stream().anyMatch(t -> t.supplier().equals(idea.supplier()) && (!series.getTyres().get().twoTypes() || t.hasTwoKinds())));
            case SHAKE_UP -> series.getSpecShare().orElse(1.0) > 0 && world.votes().proposals().stream().noneMatch(p -> p.seriesId() == series.getId() && p.idea().kind() == Kind.SHAKE_UP
                && p.passed() && p.season() > world.upcomingYear() - rules.shakeUpYears());
        };
    }
    private static int drivers(World world, Series series){
        return world.activeTeamsIn(series.getId()).size() * series.seatsPerTeam();
    }
    private static boolean races(World world, Series series, Long trackId){
        return trackId != null && SeasonCalendars.of(world).has(series.getId(), trackId);
    }
    private static boolean fits(World world, Series series, Long trackId){
        return trackId != null && !races(world, series, trackId) && world.discipline(series.getId()).racesAt(world.track(trackId).getDiscipline());
    }

    // A quarter longer or a fifth shorter, in round numbers; the same when that would go too far
    static RaceLength newLength(Series series, Kind kind){
        RaceLength now = series.getRaceLength();
        double factor = kind == Kind.LONGER_RACES ? 1.25 : 0.8;
        RaceLength next = switch(now.kind()){
            case LAPS -> RaceLength.laps(Math.max(1, (int) Math.round(now.value() * factor)));
            case TIME -> RaceLength.minutes(Math.max(5, (int) Math.round(now.value() * factor / 5) * 5));
            case DISTANCE -> RaceLength.distanceKm(Math.max(5, Math.round(now.value() * factor / 5000) * 5));
            case MILES -> RaceLength.miles(Math.max(5, Math.round(now.value() * factor / Distances.METRES_PER_MILE / 5) * 5));
        };
        boolean further = kind == Kind.LONGER_RACES, within = switch(now.kind()){
            case LAPS -> further ? next.value() <= MOST_LAPS : next.value() >= FEWEST_LAPS;
            case TIME -> further ? next.value() <= LONGEST_MINUTES : next.value() >= SHORTEST_MINUTES;
            default -> further ? next.value() <= LONGEST_METRES : next.value() >= SHORTEST_METRES;
        };
        return within ? next : now;
    }

    // First place a quarter more, or every scoring place 15% of the way up to the winner's
    static List<Integer> newPoints(World world, Series series, Idea idea){
        if(idea.kind() == Kind.OTHER_POINTS)
            return world.scoringSystem(idea.otherId()).getRacePoints();
        List<Integer> points = new ArrayList<>(world.scoringSystem(series.getScoringSystemId()).getRacePoints());
        int win = points.get(0);
        if(idea.kind() == Kind.MORE_FOR_WINNING)
            points.set(0, (int) Math.ceil(win * 1.25));
        else
            points.replaceAll(p -> p == 0 ? 0 : (int) Math.round(p + 0.15 * (win - p)));
        return points;
    }

    // About half the drivers qualify, half of them reach a one-race final
    static PlayoffFormat playoffs(World world, Series series){
        int qualifiers = Math.max(4, Math.min(16, drivers(world, series) / 4 * 2)), races = SeasonCalendars.of(world).races(series.getId()).size();
        return new PlayoffFormat(qualifiers, List.of(new PlayoffFormat.Round(races >= 16 ? 3 : 2, qualifiers / 2)), 1, PlayoffFormat.FinalRule.BEST_FINISHER, 5, 1, List.of(5, 4, 3, 2, 1));
    }

    // ---------------------------------------------------------------- in words

    private static String text(Applicant a){
        return a.name() + " to join";
    }
    static String text(World world, Series series, Idea idea){
        int cars = series.getCarsPerTeam();
        return switch(idea.kind()){
            case NEW_TEAM -> throw new IllegalArgumentException("A new team needs its details");
            case ADD_RACE -> "Add a race at " + world.track(idea.trackId()).getName();
            case DROP_RACE -> "Drop the race at " + world.track(idea.trackId()).getName();
            case SWAP_RACE -> "Race at " + world.track(idea.otherId()).getName() + " instead of " + world.track(idea.trackId()).getName();
            case LONGER_RACES, SHORTER_RACES -> (idea.kind() == Kind.LONGER_RACES ? "Longer" : "Shorter") + " races: " + newLength(series, idea.kind()) + " instead of " + series.getRaceLength();
            case STAGES -> "Races in " + STAGES + " stages, with points at the end of each";
            case NO_STAGES -> "Races without stages";
            case PLAYOFFS -> "Playoffs: the top " + playoffs(world, series).qualifiers() + " race for the title";
            case NO_PLAYOFFS -> "No playoffs: the most points win the title";
            case MORE_FOR_WINNING -> "More points for winning: " + newPoints(world, series, idea).get(0) + " instead of " + world.scoringSystem(series.getScoringSystemId()).getRacePoints().get(0);
            case CLOSER_POINTS -> "Closer points: " + joined(newPoints(world, series, idea));
            case OTHER_POINTS -> world.scoringSystem(idea.otherId()).getName() + " points: " + joined(newPoints(world, series, idea));
            case MORE_CARS -> count(cars + 1) + " a team instead of " + cars;
            case FEWER_CARS -> count(cars - 1) + " a team instead of " + cars;
            case SAME_CARS -> "The same car for every team";
            case OWN_CARS -> "Teams build their own cars";
            case ELECTRIC -> "Electric powertrains";
            case COMBUSTION -> "Combustion powertrains";
            case TYRES -> (idea.supplier() == null ? "A new tyre supplier" : idea.supplier() + " tyres") + " instead of " + series.getTyres().map(TyreSupply::supplier).orElse("none");
            case SHAKE_UP -> "Shake up the cars: new rules bring everyone closer together";
        };
    }
    public static String textFor(World world, long seriesId, Idea idea){
        return text(world, world.series(seriesId), idea);
    }
    private static String count(int cars){
        return cars + (cars == 1 ? " car" : " cars");
    }
    private static String joined(List<Integer> points){
        return String.join("-", points.stream().map(String::valueOf).toList());
    }

    // ---------------------------------------------------------------- what passes

    // Returns the team that joined, if that was the vote
    private Long apply(World world, Series series, Proposal p){
        long id = series.getId();
        Idea idea = p.idea();
        switch(idea.kind()){
            case NEW_TEAM -> { return join(world, id, p.applicant()).getId(); }
            case ADD_RACE, DROP_RACE, SWAP_RACE -> { }   // SeasonCalendars, in step 5
            case LONGER_RACES, SHORTER_RACES -> {
                world.changeRaceLength(id, newLength(series, idea.kind()));
                if(series.getTyres().isPresent())
                    new TyreEngine(dice, names).refit(world, id);
            }
            case STAGES -> {
                ScoringSystem now = world.scoringSystem(series.getScoringSystemId());
                if(now.getStagePoints().isEmpty())
                    changePoints(world, series, now.getName() + " with stages", now.getRacePoints(), now.getRacePoints().stream().map(x -> x / 2).filter(x -> x > 0).toList());
                world.changeStages(id, STAGES);
            }
            case NO_STAGES -> world.changeStages(id, 1);
            case PLAYOFFS -> world.changePlayoffs(id, playoffs(world, series));
            case NO_PLAYOFFS -> world.changePlayoffs(id, null);
            case MORE_FOR_WINNING, CLOSER_POINTS -> {
                ScoringSystem now = world.scoringSystem(series.getScoringSystemId());
                changePoints(world, series, series.getName() + " " + world.upcomingYear(), newPoints(world, series, idea), now.getStagePoints());
            }
            case OTHER_POINTS -> world.changeScoringSystem(id, idea.otherId());
            case MORE_CARS -> world.changeCarsPerTeam(id, series.getCarsPerTeam() + 1);
            case FEWER_CARS -> world.changeCarsPerTeam(id, series.getCarsPerTeam() - 1);
            case SAME_CARS -> world.changeSpec(id, 0.0);
            case OWN_CARS -> world.changeSpec(id, null);
            case ELECTRIC -> world.changeElectric(id, true);
            case COMBUSTION -> world.changeElectric(id, false);
            case TYRES -> {
                boolean two = series.getTyres().get().twoTypes();
                if(idea.supplier() == null)
                    new TyreEngine(dice, names).supplyNew(world, id, 0, two);
                else
                    new TyreEngine(dice, names).supplyFrom(world, id, idea.supplier(), two);
            }
            case SHAKE_UP -> shakeUp(world, series);
        }
        return null;
    }

    private static void changePoints(World world, Series series, String name, List<Integer> points, List<Integer> stagePoints){
        ScoringSystem now = world.scoringSystem(series.getScoringSystemId());
        ScoringSystem next = world.scoringSystems().stream().filter(s -> s.getRacePoints().equals(points) && s.getStagePoints().equals(stagePoints) && s.getPoleBonus() == now.getPoleBonus()
                && s.getFastestLapBonus() == now.getFastestLapBonus() && s.getFastestLapCutoff() == now.getFastestLapCutoff()
                && s.getQualifyingPoints().equals(now.getQualifyingPoints()) && s.getLedLapBonus() == now.getLedLapBonus() && s.getMostLapsLedBonus() == now.getMostLapsLedBonus()).findFirst()
            .orElseGet(() -> world.addScoringSystem(name, points, now.getPoleBonus(), now.getFastestLapBonus(), now.getFastestLapCutoff(), stagePoints,
                now.getQualifyingPoints(), now.getLedLapBonus(), now.getMostLapsLedBonus()));
        world.changeScoringSystem(series.getId(), next.getId());
    }

    private Team join(World world, long seriesId, Applicant a){
        TeamGenerator teams = new TeamGenerator(dice);
        long organization = a.organizationId() != null && world.organization(a.organizationId()).isActive() ? a.organizationId()
            : a.organizationId() != null ? world.addOrganization(teams.randomDetails(world, names).newOrganizationName(), teams.managementStyle(world.getRules().generation()), TeamGenerator.startingBalance(world, seriesId)).getId()   // 2.1: it closed meanwhile
            : world.addOrganization(a.organizationName(), teams.managementStyle(world.getRules().generation()), TeamGenerator.startingBalance(world, seriesId)).getId();
        Team team = world.addPlayerTeam(a.name(), seriesId, organization, a.nationality(), teams.newTeamRating(world, seriesId), Specialties.roll(dice, world.getRules().progression()));
        world.votes().payEntryFee(team.getId());
        return team;
    }

    // Every part, and every powertrain, moves about halfway to the series' average
    private void shakeUp(World world, Series series){
        List<Team> teams = world.activeTeamsIn(series.getId());
        double aero = mean(teams, t -> t.getCarParts().aerodynamics()), chassis = mean(teams, t -> t.getCarParts().chassis()), reliability = mean(teams, t -> t.getCarParts().reliability());
        for(Team t : teams){
            CarParts now = t.getCarParts();
            world.changeCarParts(t.getId(), new CarParts(pulled(world, now.aerodynamics(), aero), pulled(world, now.chassis(), chassis), pulled(world, now.reliability(), reliability)));
        }
        List<Powertrain> powertrains = world.activePowertrainsIn(series.getId());
        double power = powertrains.stream().mapToDouble(Powertrain::getPerformance).average().orElse(0), sound = powertrains.stream().mapToDouble(Powertrain::getReliability).average().orElse(0);
        for(Powertrain p : powertrains)
            world.changePowertrain(p.getId(), pulled(world, p.getPerformance(), power), pulled(world, p.getReliability(), sound));
    }
    private double pulled(World world, double now, double mean){
        VoteRules rules = world.getRules().votes();
        return CarParts.clamp(now + (mean - now) * (rules.shakeUpPull() + dice.between(-rules.shakeUpLuck(), rules.shakeUpLuck())));
    }
    private static double mean(List<Team> teams, ToDoubleFunction<Team> part){
        return teams.stream().mapToDouble(part).average().orElse(0);
    }
}
