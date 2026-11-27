package io.rollingstart;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// Championship ranking: points, then countback (most wins, then most second
// places, and so on, counting classified race positions). Whatever is still
// exactly level forms a tied group. Live tables share the position; closing a
// season settles each group with a random draw.
final class Standings {
    private Standings(){}

    // Collects points and classified positions for one driver or team
    static final class Tally {
        private final Map<Long, Integer> points = new HashMap<>();
        private final Map<Long, List<Integer>> positions = new HashMap<>();

        void enter(long id){
            points.putIfAbsent(id, 0);
            positions.putIfAbsent(id, new ArrayList<>());
        }

        void add(long id, RaceEntry entry){
            enter(id);
            points.merge(id, entry.points(), Math::addExact);
            if(entry.status().isClassified())
                positions.get(id).add(entry.position().getAsInt());
        }

        // Tied groups in championship order; members of a group are in ID order
        List<List<Standing>> groups(){
            int maxPosition = 0;
            for(List<Integer> list : positions.values())
                for(int position : list)
                    maxPosition = Math.max(maxPosition, position);
            Map<Long, int[]> counts = new HashMap<>();
            for(Map.Entry<Long, List<Integer>> entry : positions.entrySet()){
                int[] count = new int[maxPosition + 1];
                for(int position : entry.getValue())
                    count[position]++;
                counts.put(entry.getKey(), count);
            }
            Comparator<Long> championship = (a, b) -> {
                int order = Integer.compare(points.get(b), points.get(a));
                if(order != 0)
                    return order;
                int[] countA = counts.get(a);
                int[] countB = counts.get(b);
                for(int position = 1; position < countA.length; position++){
                    order = Integer.compare(countB[position], countA[position]);
                    if(order != 0)
                        return order;
                }
                return 0;
            };
            List<Long> ids = new ArrayList<>(points.keySet());
            ids.sort(championship.thenComparing(Comparator.naturalOrder()));
            List<List<Standing>> groups = new ArrayList<>();
            List<Standing> group = new ArrayList<>();
            Long previous = null;
            for(long id : ids){
                if(previous != null && championship.compare(previous, id) != 0){
                    groups.add(List.copyOf(group));
                    group.clear();
                }
                group.add(new Standing(id, points.get(id)));
                previous = id;
            }
            if(!group.isEmpty())
                groups.add(List.copyOf(group));
            return groups;
        }
    }

    // Live table: tied members share the group's first position
    static List<RankedStanding> live(List<List<Standing>> groups){
        List<RankedStanding> table = new ArrayList<>();
        int position = 1;
        for(List<Standing> group : groups){
            for(Standing standing : group)
                table.add(new RankedStanding(standing.id(), standing.points(), position));
            position += group.size();
        }
        return List.copyOf(table);
    }

    // Final table: each tied group is put in order by random draws; groups of one need no roll
    static List<Standing> settle(List<List<Standing>> groups, DiceRoller dice){
        List<Standing> table = new ArrayList<>();
        for(List<Standing> group : groups){
            List<Standing> remaining = new ArrayList<>(group);
            while(!remaining.isEmpty())
                table.add(remaining.remove(remaining.size() == 1 ? 0 : dice.draw(remaining.size())));
        }
        return List.copyOf(table);
    }
}
