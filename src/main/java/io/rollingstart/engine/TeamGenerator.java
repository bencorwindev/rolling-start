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

    // A multiple of the debt threshold of a team at this series' tier
    public static long startingBalance(World world, long seriesId){
        Series series = world.series(seriesId);
        int lowestTier = world.seriesIn(series.getPyramidId()).stream().mapToInt(Series::getTier).max().getAsInt();
        long threshold = world.getRules().economy().debtThreshold(series.getTier(), lowestTier);
        return Math.round(threshold * world.getRules().generation().startingBalanceThresholds());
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
