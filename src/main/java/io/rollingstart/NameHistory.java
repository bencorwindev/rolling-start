package io.rollingstart;

import java.util.ArrayList;
import java.util.List;

// A name that can change between seasons, remembering what it was before so history
// shows the name used at the time. Each earlier name records the last season it was
// used in; renaming during setup simply replaces the name, since nothing has run yet.
final class NameHistory {
    private String current;
    private final List<EarlierName> earlier = new ArrayList<>();   // oldest first

    NameHistory(String name){
        current = requireName(name);
    }

    String current(){
        return current;
    }

    // The name used in a season: the earliest earlier name still in use then, else the current one
    String in(int season){
        for(EarlierName e : earlier)
            if(season <= e.lastSeason())
                return e.name();
        return current;
    }

    List<EarlierName> earlier(){
        return List.copyOf(earlier);
    }

    // lastSeason is the final season of the old name, or null to replace it outright (setup).
    // Renaming twice before a season replaces the newer name rather than recording it.
    void rename(String newName, Integer lastSeason){
        requireName(newName);
        newName = newName.strip();
        if(newName.equals(current))
            throw new IllegalArgumentException("The name is already " + newName);
        EarlierName last = earlier.isEmpty() ? null : earlier.get(earlier.size() - 1);
        if(lastSeason != null && last != null && last.lastSeason() == lastSeason && last.name().equals(newName))
            earlier.remove(earlier.size() - 1);   // changed back before the name was ever used
        else if(lastSeason != null && (last == null || last.lastSeason() < lastSeason))
            earlier.add(new EarlierName(current, lastSeason));
        current = newName;
    }

    // Loading: earlier names oldest first, each ending after the one before
    void restore(List<EarlierName> saved){
        earlier.clear();
        int previous = Integer.MIN_VALUE;
        for(EarlierName e : saved == null ? List.<EarlierName>of() : saved){
            if(e.lastSeason() <= previous)
                throw new IllegalArgumentException("Earlier names must be in order of season");
            previous = e.lastSeason();
            earlier.add(e);
        }
    }

    private static String requireName(String name){
        if(name == null || name.isBlank())
            throw new IllegalArgumentException("Name must not be empty");
        return name.strip();
    }
}
