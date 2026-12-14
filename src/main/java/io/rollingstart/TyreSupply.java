package io.rollingstart;

import java.util.List;

// 2.0: a series' tyres for races with pit stops: the supplier's name and its types, from the
// fastest and shortest-lived to the slowest and longest-lived, then the ones for rain. The game
// (TyreEngine) finds the supplier when a series' pit stops are switched on. A supplier can serve
// several series: the same name, tyres and pace, with lives that suit each series' races.
// twoTypes (a series setting): whoever runs the whole race in the dry uses at least two of the
// soft, medium and hard kinds. Rain tyres lift it.
public record TyreSupply(String supplier, List<TyreType> types, boolean twoTypes) {
    public enum Kind { SOFT, MEDIUM, HARD }

    public static final int MAX_SLICKS = 7;

    // lifeKm: how far it lasts on an average car; paceLoss: lap time lost to the fastest type
    // when new, as a share (0.004 = 0.4%)
    // wetness: 0 for a dry track (slicks), 1 for a damp one (intermediates), 2 for a wet one
    public record TyreType(String name, double lifeKm, double paceLoss, int wetness) {
        public TyreType(String name, double lifeKm, double paceLoss){
            this(name, lifeKm, paceLoss, 0);
        }

        // Soft covers every softer variant and hard every harder one; null for rain tyres
        public Kind kind(){
            if(wetness > 0)
                return null;
            String lower = name.toLowerCase(java.util.Locale.ROOT);
            return lower.endsWith("soft") ? Kind.SOFT : lower.endsWith("hard") ? Kind.HARD : Kind.MEDIUM;
        }

        public TyreType {
            if(name == null || name.isBlank())
                throw new IllegalArgumentException("A tyre type needs a name");
            if(wetness < 0 || wetness > 2)
                throw new IllegalArgumentException("A tyre suits a dry, damp or wet track");
            if(!(lifeKm > 0) || !(paceLoss >= 0 && paceLoss < 1))
                throw new IllegalArgumentException("A tyre needs a positive life and a pace loss from 0 to below 1");
        }
    }

    public int slicks(){
        return (int) types.stream().filter(t -> t.wetness() == 0).count();
    }

    public TyreSupply(String supplier, List<TyreType> types){
        this(supplier, types, false);
    }

    public TyreSupply withTwoTypes(boolean on){
        return new TyreSupply(supplier, types, on);
    }
    // Whether there are two kinds of slick to ask for
    public boolean hasTwoKinds(){
        return types.stream().map(TyreType::kind).filter(java.util.Objects::nonNull).distinct().count() > 1;
    }

    // Whether a car that ran the whole race on these stints kept to the rule
    public boolean allows(List<Stint> stints, int totalLaps){
        return !twoTypes || totalLaps < 2 || stints.stream().anyMatch(s -> types.get(s.tyre()).wetness() > 0)
            || stints.stream().map(s -> types.get(s.tyre()).kind()).distinct().count() > 1;
    }

    public TyreSupply {
        if(supplier == null || supplier.isBlank())
            throw new IllegalArgumentException("A tyre supplier needs a name");
        if(types == null || types.isEmpty() || types.stream().anyMatch(java.util.Objects::isNull))
            throw new IllegalArgumentException("A supplier needs at least one tyre type");
        types = List.copyOf(types);
        if(types.get(0).wetness() != 0)
            throw new IllegalArgumentException("A supplier needs slicks");
        if(types.stream().filter(t -> t.wetness() == 0).count() > MAX_SLICKS)
            throw new IllegalArgumentException("A supplier has at most " + MAX_SLICKS + " slicks");
        if(twoTypes && types.stream().map(TyreType::kind).filter(java.util.Objects::nonNull).distinct().count() < 2)
            throw new IllegalArgumentException(supplier + " has only one kind of dry tyre, so a series can't ask for two");
        for(int i = 1; i < types.size(); i++)
            if(types.get(i).wetness() < types.get(i - 1).wetness())
                throw new IllegalArgumentException("Slicks come first, then intermediates, then wet tyres");
    }
}
