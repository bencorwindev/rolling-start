package io.rollingstart.server;

import io.rollingstart.Organization;
import io.rollingstart.Proposal;
import io.rollingstart.Proposal.Idea;
import io.rollingstart.Proposal.Kind;
import io.rollingstart.Series;
import io.rollingstart.StaffArea;
import io.rollingstart.Track;
import io.rollingstart.VoteBook;
import io.rollingstart.World;
import io.rollingstart.engine.SeasonCalendars;
import io.rollingstart.engine.VoteEngine;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// 2.0, Organization mode: the offseason's votes as the player sees them
final class VoteViews {
    private VoteViews(){}

    // This offseason's votes, the player's series first, and where they can still propose something
    static Map<String, Object> votes(World world){
        Map<String, Object> view = new LinkedHashMap<>();
        boolean opened = world.votes().isOpened();
        view.put("opened", opened);
        Long own = world.playerOrganization().map(Organization::getId).orElse(null);
        view.put("yours", own != null && world.playerRuns(StaffArea.VOTES, own));
        List<Map<String, Object>> mine = new ArrayList<>(), others = new ArrayList<>();
        if(opened)
            for(Series s : world.allSeries()){
                List<Proposal> proposals = world.votes().of(world.upcomingYear()).stream().filter(p -> p.seriesId() == s.getId()).toList();
                boolean racing = own != null && VoteEngine.votesOf(world, s.getId(), Kind.SHAKE_UP).containsKey(own);
                if(proposals.isEmpty() && !racing)
                    continue;
                Map<String, Object> row = series(world, s);
                row.put("proposals", proposals.stream().map(p -> proposal(world, p)).toList());
                row.put("whyNotPropose", VoteEngine.whyNotPropose(world, s.getId()).orElse(null));
                (racing ? mine : others).add(row);
            }
        view.put("started", opened ? world.votes().startedSeries().stream().filter(x -> x.season() == world.upcomingYear()).map(x -> series(world, world.series(x.seriesId()))).toList() : List.of());
        view.put("mine", mine);
        view.put("others", others);
        return view;
    }

    private static Map<String, Object> series(World world, Series s){
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", s.getId());
        row.put("name", s.getName());
        row.put("pyramid", world.pyramid(s.getPyramidId()).getName());
        return row;
    }

    static Map<String, Object> proposal(World world, Proposal p){
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", p.id());
        row.put("season", p.season());
        row.put("series", world.series(p.seriesId()).getName(p.season()));
        row.put("text", p.text());
        row.put("kind", kind(p.idea().kind()));
        row.put("status", p.status().name());
        row.put("by", p.organizationId() == null ? null : BrowseViews.orgLink(world, p.organizationId()));
        row.put("organization", p.applicant() == null ? null : p.applicant().organizationId() == null ? p.applicant().organizationName() : world.organization(p.applicant().organizationId()).getName());
        row.put("team", p.teamId() == null ? null : BrowseViews.teamLink(world, p.teamId()));
        row.put("votesFor", p.votesFor());
        row.put("votesAgainst", p.votes() - p.votesFor());
        row.put("ballots", p.ballots().stream().map(b -> {
            Map<String, Object> ballot = voter(world, b.organizationId(), b.ownerId(), b.votes());
            ballot.put("yes", b.yes());
            return ballot;
        }).toList());
        if(p.isOpen()){
            row.put("yourVote", VoteEngine.waitsForPlayer(world, p));
            row.putAll(guess(world, p.seriesId(), p.idea(), p.applicant(), p.organizationId()));
        }
        return row;
    }
    private static String kind(Kind kind){
        return kind == Kind.NEW_TEAM ? "New team" : kind.isCalendar() ? "Calendar" : "Rules";
    }
    private static Map<String, Object> voter(World world, long organizationId, Long ownerId, int votes){
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("organization", BrowseViews.orgLink(world, organizationId));
        row.put("owner", ownerId == null ? null : OwnerViews.link(world.owners().owner(ownerId)));
        row.put("votes", votes);
        row.put("you", world.isPlayers(organizationId));
        return row;
    }

    // How the others would probably vote, and how many votes it takes
    static Map<String, Object> guess(World world, long seriesId, Idea idea, Proposal.Applicant applicant, Long proposer){
        Map<String, Object> view = new LinkedHashMap<>();
        int votes = VoteEngine.votesOf(world, seriesId, idea.kind()).values().stream().mapToInt(v -> v).sum();
        view.put("votes", votes);
        view.put("needed", VoteEngine.needed(world, idea.kind(), votes));
        view.put("ownVotes", world.playerOrganization().map(o -> VoteEngine.votesOf(world, seriesId, idea.kind()).getOrDefault(o.getId(), 0)).orElse(0));
        view.put("guesses", VoteEngine.guesses(world, seriesId, idea, applicant, proposer).stream().map(g -> {
            Map<String, Object> row = voter(world, g.organizationId(), world.owners().currentOf(g.organizationId()).map(o -> o.ownerId()).orElse(null), g.votes());
            row.put("mood", g.mood().name());
            return row;
        }).toList());
        return view;
    }

    // What the player could propose in a series
    static Map<String, Object> ideas(World world, long seriesId){
        Series s = world.series(seriesId);
        Map<String, Object> view = series(world, s);
        view.put("whyNot", VoteEngine.whyNotPropose(world, seriesId).orElse(null));
        view.put("rules", VoteEngine.regulations(world, seriesId).stream().map(i -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("kind", i.kind().name());
            row.put("otherId", i.otherId());
            row.put("supplier", i.supplier());
            row.put("text", VoteEngine.textFor(world, seriesId, i));
            return row;
        }).toList());
        if(!s.isClass()){   // a class races where its series does
            view.put("races", SeasonCalendars.of(world).races(seriesId).stream().map(r -> {
                Map<String, Object> row = track(world, r.trackId());
                row.put("week", r.week());
                row.put("race", r.name());
                return row;
            }).toList());
            view.put("tracks", VoteEngine.newTracks(world, seriesId).stream().map(t -> track(world, t.getId())).toList());
        }
        return view;
    }
    private static Map<String, Object> track(World world, long id){
        Track t = world.track(id);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", id);
        row.put("name", t.getName());
        row.put("country", t.getCountry().name());
        row.put("type", t.getTrackType().name().toLowerCase());
        return row;
    }

    // ---------------------------------------------------------------- news

    record Story(String headline, Long teamId, boolean players){}

    // What passed before a season (new teams are news already), and everything in the player's series
    static List<Story> news(World world, int year){
        List<Story> stories = new ArrayList<>();
        for(VoteBook.Started s : world.votes().startedSeries())
            if(s.season() == year)
                stories.add(new Story("A new series starts: the " + world.series(s.seriesId()).getName(year), null, true));
        Long own = world.playerOrganization().map(Organization::getId).orElse(null);
        for(Proposal p : world.votes().of(year)){
            if(p.status() == Proposal.Status.OPEN || p.status() == Proposal.Status.DROPPED || p.passed() && p.idea().kind() == Kind.NEW_TEAM)
                continue;
            boolean players = own != null && world.teams().stream().anyMatch(t -> t.getOrganizationId(year) == own && t.getSeriesId() == p.seriesId());
            if(!p.passed() && !players)
                continue;
            String score = " (" + p.votesFor() + "–" + (p.votes() - p.votesFor()) + ")";
            stories.add(new Story(world.series(p.seriesId()).getName(year) + " teams " + (p.passed() ? "vote for: " : "turn down: ") + p.text() + score, null, players));
        }
        for(VoteBook.EntryFee f : world.votes().fees())
            if(f.season() == year && own != null && world.team(f.teamId()).getOrganizationId(year) == own)
                stories.add(new Story(world.team(f.teamId()).getName(year) + " pay " + NewsViews.dollars(f.total()) + " to join the " + world.series(f.seriesId()).getName(year), f.teamId(), true));
        return stories;
    }
}
