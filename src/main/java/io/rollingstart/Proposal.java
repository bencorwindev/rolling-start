package io.rollingstart;

import java.util.List;

// 2.0, Organization mode: something the teams of a series voted on, or will, before a season.
// organizationId is whose idea it was; null for a new organization that wants to join. `text`
// says what it is, in the names of the time. teamId is the team that joined, once it has.
// `needed` is the votes it took out of `votes`; ballots are dropped after some seasons.
public record Proposal(long id, int season, long seriesId, Idea idea, Long organizationId, String text, Applicant applicant,
                       Status status, int votesFor, int votes, int needed, List<Ballot> ballots, Long teamId) {
    public enum Status { OPEN, PASSED, FAILED, DROPPED }   // DROPPED: something else made it impossible before the vote

    public enum Kind {
        NEW_TEAM, ADD_RACE, DROP_RACE, SWAP_RACE,
        LONGER_RACES, SHORTER_RACES, STAGES, NO_STAGES, PLAYOFFS, NO_PLAYOFFS, MORE_FOR_WINNING, CLOSER_POINTS, OTHER_POINTS,
        MORE_CARS, FEWER_CARS, SAME_CARS, OWN_CARS, ELECTRIC, COMBUSTION, TYRES, SHAKE_UP;

        public boolean isCalendar(){
            return this == ADD_RACE || this == DROP_RACE || this == SWAP_RACE;
        }
        public boolean isRegulation(){
            return this != NEW_TEAM && !isCalendar();
        }
        // Only one of each group a year in a series
        public int group(){
            return switch(this){
                case LONGER_RACES, SHORTER_RACES -> 1;
                case STAGES, NO_STAGES -> 2;
                case PLAYOFFS, NO_PLAYOFFS -> 3;
                case MORE_FOR_WINNING, CLOSER_POINTS, OTHER_POINTS -> 4;
                case MORE_CARS, FEWER_CARS -> 5;
                case SAME_CARS, OWN_CARS -> 6;
                case ELECTRIC, COMBUSTION -> 7;
                case TYRES -> 8;
                case SHAKE_UP -> 9;
                default -> 0;
            };
        }
    }

    // trackId: the race to add or drop; otherId: the track that replaces it, or the points system; supplier: whose tyres, null for a new one
    public record Idea(Kind kind, Long trackId, Long otherId, String supplier){
        public Idea {
            if(kind == null)
                throw new IllegalArgumentException("Choose what to propose");
        }
        public static Idea of(Kind kind){
            return new Idea(kind, null, null, null);
        }
    }
    // A team that wants to join; organizationId is null for a new organization, called organizationName
    public record Applicant(String name, Nationality nationality, Long organizationId, String organizationName){}

    // An owner's votes, one for each of their teams that raced in the series
    public record Ballot(long organizationId, Long ownerId, int votes, boolean yes){}

    public Proposal {
        if(idea == null || text == null || status == null)
            throw new IllegalArgumentException("A proposal needs an idea");
        if((idea.kind() == Kind.NEW_TEAM) != (applicant != null))
            throw new IllegalArgumentException("Only a new team applies to join");
        ballots = ballots == null ? List.of() : List.copyOf(ballots);
    }

    public boolean isOpen(){
        return status == Status.OPEN;
    }
    public boolean passed(){
        return status == Status.PASSED;
    }
    Proposal decided(Status status, int votesFor, int votes, int needed, List<Ballot> ballots, Long teamId){
        return new Proposal(id, season, seriesId, idea, organizationId, text, applicant, status, votesFor, votes, needed, ballots, teamId);
    }
    Proposal withoutBallots(){
        return new Proposal(id, season, seriesId, idea, organizationId, text, applicant, status, votesFor, votes, needed, List.of(), teamId);
    }
}
