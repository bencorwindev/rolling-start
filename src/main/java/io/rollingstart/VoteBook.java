package io.rollingstart;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

// 2.0, Organization mode: what the teams of each series voted on before each season, and what new
// teams paid to join. Votes happen in offseason step 4, before new teams are planned; VoteEngine
// makes the proposals, holds the votes and changes what passes.
public final class VoteBook {
    // A team's fee for joining a running series, shared equally among the teams that raced there
    public record EntryFee(int season, long seriesId, long teamId, int teams, long each){
        public long total(){
            return each * teams;
        }
    }

    // A series the game started, and its first season
    public record Started(int season, long seriesId){}

    private final World world;
    private final List<Started> started = new ArrayList<>();
    private final List<Proposal> proposals = new ArrayList<>();
    private final List<EntryFee> fees = new ArrayList<>();
    private int openedFor;   // the last season votes were held for

    VoteBook(World world){
        this.world = world;
    }

    // ---------------------------------------------------------------- changes

    public void open(){
        world.requireVotes("Voting");
        if(isOpened())
            throw new IllegalStateException("This offseason's votes have already started");
        openedFor = world.upcomingYear();
        int old = openedFor - world.getRules().votes().keepBallots();
        proposals.replaceAll(p -> p.season() < old && !p.ballots().isEmpty() ? p.withoutBallots() : p);
    }
    public Proposal propose(long seriesId, Proposal.Idea idea, Long organizationId, String text, Proposal.Applicant applicant){
        requireOpened();
        world.series(seriesId);
        if(organizationId != null)
            world.organization(organizationId);
        Proposal proposal = new Proposal(proposals.size(), openedFor, seriesId, idea, organizationId, text, applicant, Proposal.Status.OPEN, 0, 0, 0, List.of(), null);
        proposals.add(proposal);
        return proposal;
    }
    public Proposal decide(long id, Proposal.Status status, int votesFor, int votes, int needed, List<Proposal.Ballot> ballots, Long teamId){
        requireOpened();
        Proposal proposal = proposal(id);
        if(!proposal.isOpen() || status == Proposal.Status.OPEN)
            throw new IllegalStateException("That vote is over");
        Proposal decided = proposal.decided(status, votesFor, votes, needed, ballots, teamId);
        proposals.set((int) id, decided);
        return decided;
    }
    // Nobody to pay when the series is new
    public Optional<EntryFee> payEntryFee(long teamId){
        Team team = world.team(teamId);
        int season = world.upcomingYear();
        if(team.getFirstSeason() != season || fees.stream().anyMatch(f -> f.teamId() == teamId))
            throw new IllegalStateException(team.getName() + " has already joined");
        List<Team> others = world.activeTeamsIn(team.getSeriesId()).stream().filter(t -> t.getFirstSeason() < season).toList();
        if(others.isEmpty())
            return Optional.empty();
        long each = Math.round(world.getRules().votes().entryFee() * world.debtThreshold(teamId)) / others.size();
        if(each == 0)
            return Optional.empty();
        EntryFee fee = new EntryFee(season, team.getSeriesId(), teamId, others.size(), each);
        world.organization(team.getOrganizationId()).adjustBalance(-fee.total());
        others.forEach(t -> world.organization(t.getOrganizationId()).adjustBalance(each));
        fees.add(fee);
        return Optional.of(fee);
    }

    public void seriesStarted(long seriesId){
        requireOpened();
        world.series(seriesId);
        started.add(new Started(openedFor, seriesId));
    }

    private void requireOpened(){
        world.requireVotes("Voting");
        if(!isOpened())
            throw new IllegalStateException("This offseason's votes haven't started");
    }

    // ---------------------------------------------------------------- lookups

    // Whether votes for the coming season have started
    public boolean isOpened(){
        return world.phase() == World.Phase.OFFSEASON && openedFor == world.upcomingYear();
    }
    public Proposal proposal(long id){
        if(id < 0 || id >= proposals.size())
            throw new IllegalArgumentException("There is no vote " + id);
        return proposals.get((int) id);
    }
    public List<Proposal> proposals(){
        return Collections.unmodifiableList(proposals);
    }
    public List<Proposal> of(int season){
        return proposals.stream().filter(p -> p.season() == season).toList();
    }
    public List<Started> startedSeries(){
        return Collections.unmodifiableList(started);
    }
    public List<EntryFee> fees(){
        return Collections.unmodifiableList(fees);
    }

    // ---------------------------------------------------------------- saves

    record Save(int openedFor, List<Proposal> proposals, List<EntryFee> fees, List<Started> started){}   // started null in the first build with votes

    Save toSave(){
        return world.player().isEmpty() ? null : new Save(openedFor, List.copyOf(proposals), List.copyOf(fees), List.copyOf(started));
    }

    void restore(Save save){
        if(save == null)
            return;
        openedFor = save.openedFor();
        Set<Long> organizations = new LinkedHashSet<>();
        for(Proposal p : save.proposals()){
            if(p.id() != proposals.size())
                throw new IllegalArgumentException("The save's votes are out of order");
            world.series(p.seriesId());
            if(p.organizationId() != null)
                organizations.add(p.organizationId());
            p.ballots().forEach(b -> organizations.add(b.organizationId()));
            if(p.teamId() != null)
                world.team(p.teamId());
            proposals.add(p);
        }
        organizations.forEach(world::organization);
        for(EntryFee f : save.fees()){
            world.team(f.teamId());
            fees.add(f);
        }
        if(save.started() != null)
            for(Started s : save.started()){
                world.series(s.seriesId());
                started.add(s);
            }
    }
}
