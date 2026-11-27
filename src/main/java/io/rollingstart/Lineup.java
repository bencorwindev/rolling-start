package io.rollingstart;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;

// Who drives each of a team's cars in one round, in car order. An empty seat
// means nobody was available. Substitutes need no flag: a driver without this
// team's race contract is a substitute. World checks the seat count against the
// series' cars per team and that no driver is in two lineups in one round.
public class Lineup {
    private final long id;
    private final int season;
    private final int round;
    private final long teamId;
    private final List<OptionalLong> seats;

    Lineup(long id, int season, int round, long teamId, List<OptionalLong> seats){
        this.id = id;
        this.season = season;
        if(round < 1)
            throw new IllegalArgumentException("Round must be at least 1");
        this.round = round;
        this.teamId = teamId;
        if(seats == null || seats.isEmpty())
            throw new IllegalArgumentException("Seats must not be empty");
        List<Long> seen = new ArrayList<>();
        for(OptionalLong seat : seats){
            if(seat == null)
                throw new IllegalArgumentException("Seats cannot contain null values; use OptionalLong.empty() for an empty seat");
            if(seat.isPresent()){
                if(seen.contains(seat.getAsLong()))
                    throw new IllegalArgumentException("Driver " + seat.getAsLong() + " is in more than one seat");
                seen.add(seat.getAsLong());
            }
        }
        this.seats = List.copyOf(seats);
    }

    public int seatCount(){
        return seats.size();
    }

    // Driver IDs of filled seats, in car order
    public List<Long> drivers(){
        List<Long> drivers = new ArrayList<>();
        for(OptionalLong seat : seats)
            seat.ifPresent(drivers::add);
        return List.copyOf(drivers);
    }

    public boolean contains(long driverId){
        return drivers().contains(driverId);
    }

    public int emptySeatCount(){
        return seatCount() - drivers().size();
    }

    @Override
    public String toString(){
        StringBuilder seatsStr = new StringBuilder();
        for(int i = 0; i < seats.size(); i++){
            if(i > 0)
                seatsStr.append(", ");
            seatsStr.append(seats.get(i).isPresent() ? String.valueOf(seats.get(i).getAsLong()) : "empty");
        }
        return "Lineup " + id + ": team " + teamId + ", " + season + " round " + round + " [" + seatsStr + "]";
    }

    @Override
    public boolean equals(Object obj){
        if(obj == null || (this.getClass() != obj.getClass()))
            return false;
        Lineup lineup = (Lineup) obj;
        return this.id == lineup.getId();
    }
    @Override
    public int hashCode(){
        return Long.hashCode(id);
    }

    // Accessor methods below
    public long getId(){
        return id;
    }
    public int getSeason(){
        return season;
    }
    public int getRound(){
        return round;
    }
    public long getTeamId(){
        return teamId;
    }
    public List<OptionalLong> getSeats(){
        return seats;
    }
}
