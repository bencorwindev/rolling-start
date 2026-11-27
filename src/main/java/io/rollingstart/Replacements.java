package io.rollingstart;

import java.util.List;

// Who may fill a team's open race seat during a season: the first source in
// order that has anyone available, and the drivers in it that may be signed
// (for reserves and academy drivers, only the best rated).
public record Replacements(Source source, List<Long> drivers) {
    public enum Source { RESERVE, ACADEMY, FREE_AGENT, LOWER_TIER }

    public Replacements {
        if(source == null || drivers == null || drivers.isEmpty())
            throw new IllegalArgumentException("Replacements need a source and at least one driver");
        drivers = List.copyOf(drivers);
    }
}
