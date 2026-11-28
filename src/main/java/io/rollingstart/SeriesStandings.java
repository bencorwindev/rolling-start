package io.rollingstart;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

// A series' final driver and team championship tables, stored when the season
// closes. Ties on points were settled by countback (most wins, then most second
// places, and so on) and then a random draw, so the order is a stored fact.
// Team points include everything scored in the team's cars, substitutes included.
//
// With playoffs, the driver table is in playoff order (champion first) and shows each
// driver's season points, so it need not be in points order.
//
// sharedChampions (shared cars, no playoffs): every driver level on points with the
// leader is a champion, as a car's crew shares its title.
public record SeriesStandings(List<Standing> drivers, List<Standing> teams, boolean playoffs, boolean sharedChampions) {
    public SeriesStandings(List<Standing> drivers, List<Standing> teams){
        this(drivers, teams, false, false);
    }

    public SeriesStandings(List<Standing> drivers, List<Standing> teams, boolean playoffs){
        this(drivers, teams, playoffs, false);
    }

    public SeriesStandings {
        drivers = checked(drivers, "Driver", !playoffs);
        teams = checked(teams, "Team", true);
    }

    private static List<Standing> checked(List<Standing> table, String label, boolean pointsOrder){
        if(table == null || table.isEmpty())
            throw new IllegalArgumentException(label + " standings must not be empty");
        Set<Long> ids = new HashSet<>();
        for(int i = 0; i < table.size(); i++){
            Standing standing = table.get(i);
            if(standing == null)
                throw new IllegalArgumentException(label + " standings cannot contain null values");
            if(!ids.add(standing.id()))
                throw new IllegalArgumentException(label + " " + standing.id() + " appears more than once");
            if(pointsOrder && i > 0 && standing.points() > table.get(i - 1).points())
                throw new IllegalArgumentException(label + " standings must be in points order");
        }
        return List.copyOf(table);
    }

    // The first champion in the table (with shared cars, the crewmates level with them are champions too)
    public long driverChampion(){
        return drivers.get(0).id();
    }

    // Every driver champion: the leader, and with shared champions everyone level on points with them
    public List<Long> driverChampions(){
        if(!sharedChampions)
            return List.of(drivers.get(0).id());
        int top = drivers.get(0).points();
        return drivers.stream().takeWhile(s -> s.points() == top).map(Standing::id).toList();
    }

    public boolean isDriverChampion(long driverId){
        return driverChampions().contains(driverId);
    }

    public long teamChampion(){
        return teams.get(0).id();
    }

    // 1-based championship position, or 0 if the driver is not in the table
    public int driverPosition(long driverId){
        return position(drivers, driverId);
    }

    public int teamPosition(long teamId){
        return position(teams, teamId);
    }

    private static int position(List<Standing> table, long id){
        for(int i = 0; i < table.size(); i++)
            if(table.get(i).id() == id)
                return i + 1;
        return 0;
    }
}
