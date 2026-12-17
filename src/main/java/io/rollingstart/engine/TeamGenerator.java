package io.rollingstart.engine;

import io.rollingstart.DiceRoller;
import io.rollingstart.GenerationRules;
import io.rollingstart.ManagementStyle;
import io.rollingstart.Nationality;
import io.rollingstart.Organization;
import io.rollingstart.PlannedTeam;
import io.rollingstart.Series;
import io.rollingstart.Team;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

// New teams in offseason step 4. World rolls the plan (planNewTeams) and only
// founds teams from it; the user names each team and picks an existing
// organization or names a new one; found() rolls everything else.
public final class TeamGenerator {
    // What the user decides: the team's name and nationality, and either an existing
    // organization or a name for a new one
    public record TeamDetails(String name, Nationality nationality, Optional<Long> organizationId, String newOrganizationName){
        public TeamDetails {
            if(organizationId == null)
                throw new IllegalArgumentException("Organization ID must not be null; use Optional.empty() for a new organization");
            if(organizationId.isEmpty() && (newOrganizationName == null || newOrganizationName.isBlank()))
                throw new IllegalArgumentException("A new organization needs a name");
        }
        public static TeamDetails existing(String name, Nationality nationality, long organizationId){
            return new TeamDetails(name, nationality, Optional.of(organizationId), null);
        }
        public static TeamDetails withNewOrganization(String name, Nationality nationality, String organizationName){
            return new TeamDetails(name, nationality, Optional.empty(), organizationName);
        }
    }

    // Asked once per new team; the browser UI implements it
    public interface TeamNaming {
        TeamDetails nameTeam(World world, Series series, PlannedTeam.Kind kind);
    }

    private final DiceRoller dice;

    public TeamGenerator(DiceRoller dice){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
    }

    // Founds every team still planned this offseason, asking for each one's details
    public List<Team> foundAll(World world, TeamNaming naming){
        List<Team> teams = new ArrayList<>();
        for(PlannedTeam planned : world.pendingNewTeams())
            teams.add(found(world, planned, naming.nameTeam(world, world.series(planned.seriesId()), planned.kind())));
        return List.copyOf(teams);
    }

    public Team found(World world, PlannedTeam newTeam, TeamDetails details){
        requireOffseason(world);
        if(!world.pendingNewTeams().contains(newTeam))
            throw new IllegalStateException("That team isn't in this offseason's plan");
        GenerationRules rules = world.getRules().generation();
        long organizationId = details.organizationId().isPresent() ? details.organizationId().get()
            : world.addOrganization(details.newOrganizationName(), managementStyle(rules), startingBalance(world, newTeam.seriesId())).getId();
        double rating = newTeam.kind() == PlannedTeam.Kind.REQUIRED ? requiredRating(rules) : expansionRating(world, newTeam.seriesId(), rules);
        var specialties = Specialties.roll(dice, world.getRules().progression());
        return newTeam.kind() == PlannedTeam.Kind.REQUIRED
            ? world.addRequiredTeam(details.name(), newTeam.seriesId(), organizationId, details.nationality(), rating, specialties)
            : world.addExpansionTeam(details.name(), newTeam.seriesId(), organizationId, details.nationality(), rating, specialties);
    }

    // During setup: a starting team with the user's details; its rating (clustered around
    // the usual center), car specialties and any new organization's style and balance are rolled
    // 1.3: the same team (name, nationality, organization) in other series, each with its own
    // rolled rating and car; every series is checked for room before any team is founded
    public List<Team> copyStartingTeam(World world, long teamId, List<Long> seriesIds){
        Team source = world.team(teamId);
        if(seriesIds == null || seriesIds.isEmpty())
            throw new IllegalArgumentException("Choose at least one series");
        if(new java.util.HashSet<>(seriesIds).size() != seriesIds.size())
            throw new IllegalArgumentException("A series is listed twice");
        for(long seriesId : seriesIds){
            Series series = world.series(seriesId);
            if(seriesId == source.getSeriesId())
                throw new IllegalArgumentException(source.getName() + " already races in " + series.getName());
            if(world.activeTeamsIn(seriesId).size() >= series.getMaxTeams())
                throw new IllegalStateException(series.getName() + " already has its maximum of " + series.getMaxTeams() + " teams");
        }
        List<Team> copies = new java.util.ArrayList<>();
        for(long seriesId : seriesIds)
            copies.add(foundStartingTeam(world, seriesId, TeamDetails.existing(source.getName(), source.getNationality(), source.getOrganizationId())));
        return List.copyOf(copies);
    }

    // 2.0: a made-up team in the same way, for a computer's new team
    public TeamDetails randomDetails(World world, NameGenerator names){
        java.util.Set<String> used = new java.util.HashSet<>();
        world.teams().forEach(t -> used.add(t.getName()));
        world.organizations().forEach(o -> used.add(o.getName()));
        return randomDetails(used, names);
    }
    private TeamDetails randomDetails(java.util.Set<String> used, NameGenerator names){
        Nationality[] all = Nationality.values();
        Nationality country = all[dice.roll(all.length) - 1];
        String[] parts = names.name(country, false, dice).split(" ");
        String family = parts[parts.length - 1];
        String team = family + " Racing", organization = family + " Motorsport";
        for(int n = 2; used.contains(team) || used.contains(organization); n++){
            team = family + " Racing " + n;
            organization = family + " Motorsport " + n;
        }
        used.add(team);
        used.add(organization);
        return TeamDetails.withNewOrganization(team, country, organization);
    }

    // 2.1: which of an organization's team names a new or bought team races under: likelier the more
    // prestigious the series it comes from (World.seatScore), and less likely the more teams have
    // raced under it already, at any time. Empty if there's none to choose from.
    static Optional<Team> borrowedName(World world, List<Team> candidates, DiceRoller dice){
        java.util.Map<String, Team> byName = new java.util.LinkedHashMap<>();   // a name two of its teams share comes from the more prestigious
        candidates.stream().sorted(java.util.Comparator.comparingDouble((Team t) -> -world.seatScore(world.series(t.getSeriesId()))).thenComparingLong(Team::getId))
            .forEach(t -> byName.putIfAbsent(t.getName(), t));
        if(byName.isEmpty())
            return Optional.empty();
        java.util.Map<String, Integer> uses = new java.util.HashMap<>();
        for(Team t : world.teams()){
            java.util.Set<String> names = new java.util.HashSet<>();
            names.add(t.getName());
            t.getEarlierNames().forEach(e -> names.add(e.name()));
            names.forEach(n -> uses.merge(n, 1, Integer::sum));
        }
        List<Team> named = List.copyOf(byName.values());
        List<Integer> weights = named.stream().map(t -> (int) Math.max(1, Math.round(1000 * world.seatScore(world.series(t.getSeriesId())) / uses.getOrDefault(t.getName(), 1)))).toList();
        return Optional.of(named.get(Weighted.pick(dice, weights)));
    }

    // 2.1: a new team the game names itself. With UniverseRules.existingOrganizationChance an
    // existing computer organization founds it, under the name one of its teams races under (borrowedName), if one
    // has the series' founding balance, no team in the series (or its classes) and a name nobody
    // there uses; those with a team in the same pyramid three times as likely. Otherwise a new one.
    public TeamDetails newTeamDetails(World world, long seriesId, NameGenerator names){
        return newTeamDetails(world, seriesId, names, java.util.Set.of());
    }
    // busy: organizations already founding a team this offseason
    public TeamDetails newTeamDetails(World world, long seriesId, NameGenerator names, java.util.Set<Long> busy){
        double chance = world.getRules().universe().existingOrganizationChance();
        if(chance > 0 && dice.chance(chance)){
            Series series = world.series(seriesId);
            long host = world.hostOf(seriesId).getId(), cost = startingBalance(world, seriesId);
            java.util.Set<String> taken = new java.util.HashSet<>();
            world.teams().stream().filter(t -> t.getStatus() == io.rollingstart.TeamStatus.ACTIVE && world.hostOf(t.getSeriesId()).getId() == host).forEach(t -> taken.add(t.getName()));
            List<TeamDetails> options = new ArrayList<>();
            List<Integer> weights = new ArrayList<>();
            for(Organization o : world.organizations()){
                if(!o.isActive() || world.isPlayers(o.getId()) || busy.contains(o.getId()) || o.getBalance() < cost)
                    continue;
                List<Team> own = world.activeTeamsOf(o.getId());
                if(own.stream().anyMatch(t -> world.hostOf(t.getSeriesId()).getId() == host))
                    continue;
                java.util.Optional<Team> named = borrowedName(world, own.stream().filter(t -> !taken.contains(t.getName())).toList(), dice);
                if(named.isEmpty())
                    continue;
                options.add(TeamDetails.existing(named.get().getName(), named.get().getNationality(), o.getId()));
                weights.add(own.stream().anyMatch(t -> world.series(t.getSeriesId()).getPyramidId() == series.getPyramidId()) ? 3 : 1);
            }
            if(!options.isEmpty())
                return options.get(Weighted.pick(dice, weights));
        }
        return randomDetails(world, names);
    }

    // 1.3: up to the series' free places of starting teams with everything rolled: a random
    // nationality, a surname from it for "<name> Racing" and its own new "<name> Motorsport"
    // organization, never repeating a team or organization name already in the universe
    public List<Team> randomStartingTeams(World world, long seriesId, int count, NameGenerator names){
        Objects.requireNonNull(names, "Name generator must not be null");
        Series series = world.series(seriesId);
        int room = series.getMaxTeams() - world.activeTeamsIn(seriesId).size();
        if(count < 1)
            throw new IllegalArgumentException("Add at least one team");
        if(count > room)
            throw new IllegalStateException(series.getName() + " has room for " + room + (room == 1 ? " more team" : " more teams"));
        java.util.Set<String> used = new java.util.HashSet<>();
        world.teams().forEach(t -> used.add(t.getName()));
        world.organizations().forEach(o -> used.add(o.getName()));
        List<Team> teams = new ArrayList<>();
        for(int i = 0; i < count; i++)
            teams.add(foundStartingTeam(world, seriesId, randomDetails(used, names)));
        return List.copyOf(teams);
    }

    public Team foundStartingTeam(World world, long seriesId, TeamDetails details){
        if(world.phase() != World.Phase.SETUP)
            throw new IllegalStateException("Starting teams are founded during setup");
        if(!world.drivers().isEmpty())
            throw new IllegalStateException("The drivers are generated, so the teams are fixed until the first offseason");
        GenerationRules rules = world.getRules().generation();
        Series series = world.series(seriesId);
        if(world.activeTeamsIn(seriesId).size() >= series.getMaxTeams())   // checked first, so no organization is left without a team
            throw new IllegalStateException(series.getName() + " already has its maximum of " + series.getMaxTeams() + " teams");
        details.organizationId().ifPresent(id -> {
            if(!world.organization(id).isActive())
                throw new IllegalStateException("Organization " + id + " is inactive");
        });
        long organizationId = details.organizationId().isPresent() ? details.organizationId().get()
            : world.addOrganization(details.newOrganizationName(), managementStyle(rules), startingBalance(world, seriesId)).getId();
        double rating = requiredRating(rules);
        var specialties = Specialties.roll(dice, world.getRules().progression());
        return world.addStartingTeam(details.name(), seriesId, organizationId, details.nationality(), Math.max(0.5, Math.min(2.5, rating)), specialties);
    }

    public ManagementStyle managementStyle(GenerationRules rules){
        return ManagementStyle.values()[Weighted.pick(dice, rules.styleWeights())];
    }

    // A multiple of the series' size
    public static long startingBalance(World world, long seriesId){
        return Math.round(world.seriesSize(seriesId) * world.getRules().generation().startingBalanceThresholds());
    }

    // 2.0: a team joining a running series outside the plan starts below its average
    double newTeamRating(World world, long seriesId){
        GenerationRules rules = world.getRules().generation();
        return world.activeTeamsIn(seriesId).isEmpty() ? requiredRating(rules) : expansionRating(world, seriesId, rules);
    }

    private double requiredRating(GenerationRules rules){
        return clean(Weighted.clustered(dice, rules.teamRatingCenter(), rules.teamRatingSpread()));
    }

    // Clustered below the series' current average and always under it
    private double expansionRating(World world, long seriesId, GenerationRules rules){
        double average = world.activeTeamsIn(seriesId).stream().mapToDouble(Team::getRating).average().orElse(rules.teamRatingCenter());
        double rating = Weighted.clustered(dice, average - rules.expansionBelowAverage(), rules.teamRatingSpread());
        double ceiling = Math.ceil(average * 100.0 - 1e-9) / 100.0 - 0.01;   // the highest 2-decimal rating strictly below the average
        return Math.max(0.5, Math.min(clean(rating), clean(ceiling)));
    }

    private static double clean(double rating){
        return Math.round(rating * 100.0) / 100.0;
    }

    private static void requireOffseason(World world){
        if(world.phase() != World.Phase.OFFSEASON)
            throw new IllegalStateException("New teams are founded in the offseason");
    }

    // The organization an existing-organization choice refers to, for interfaces listing choices
    public static List<Organization> activeOrganizations(World world){
        return world.organizations().stream().filter(Organization::isActive).toList();
    }
}
