package io.rollingstart;

// 2.0: weather, safety cars and red flags, in every series (safety cars can be switched off).
//
// Rain: a track's chance times rainScale (0: it never rains). Of wet races, rainAllRace are wet
//   throughout, rainArrives start dry and the rest dry out; heavyRain is the chance that rain is
//   heavy. Ovals wait for a dry track. Retirements are dampRisk or wetRisk more likely at that share of
//   the race; laps are dampPace or wetPace slower.
// Safety cars: a car stopping on track brings one out with roadCaution, ovalCaution or
//   streetCaution, wetCaution times that in the rain. On an oval another follows with
//   ovalFollowUp. They last cautionKm, at cautionPace times a normal lap. cautionScale 0: never.
// Red flags: redFlag of the cautions, and stormStop of the spells of heavy rain, stop the race.
// The field closes up: gapKept of each gap is left, though a lapped car stays lapped. A stop
//   behind the safety car costs cautionStop of the usual pit lane time.
// The wrong tyres cost these shares of a lap: slicks on a damp or wet track, intermediates on a dry
//   or wet one, wet tyres on a dry or damp one. A driver's wet skill counts dampSkill on a damp track.
public record EventRules(
        double rainScale, double rainAllRace, double rainArrives, double heavyRain, double dampRisk, double wetRisk, double dampPace, double wetPace,
        double cautionScale, double roadCaution, double ovalCaution, double streetCaution, double wetCaution, double ovalFollowUp, double cautionKm, double cautionPace,
        double redFlag, double stormStop, double gapKept, double cautionStop,
        double slickOnDamp, double slickOnWet, double interOnDry, double interOnWet, double wetOnDry, double wetOnDamp, double dampSkill, int minLaps) {

    public EventRules {
        for(double share : new double[]{rainScale, rainAllRace, rainArrives, rainAllRace + rainArrives, heavyRain, cautionScale, roadCaution, ovalCaution, streetCaution, ovalFollowUp, redFlag, stormStop, gapKept, cautionStop, dampSkill})
            if(!(share >= 0 && share <= 1))
                throw new IllegalArgumentException("Weather and safety car chances must be from 0 to 1");
        for(double value : new double[]{dampRisk, wetRisk, dampPace, wetPace, slickOnDamp, slickOnWet, interOnDry, interOnWet, wetOnDry, wetOnDamp})
            if(!(value >= 0))
                throw new IllegalArgumentException("What the weather costs must not be negative");
        if(!(wetCaution >= 1 && cautionKm > 0 && cautionPace >= 1) || minLaps < 2 || ovalFollowUp > 0.9)
            throw new IllegalArgumentException("Safety car values are out of range");
    }

    public static EventRules defaults(){
        return new EventRules(1, 0.4, 0.3, 0.35, 0.3, 0.6, 0.06, 0.12,
            1, 0.2, 0.35, 0.45, 1.5, 0.35, 14, 1.6,
            0.05, 0.1, 0.15, 0.5,
            0.04, 0.12, 0.03, 0.02, 0.05, 0.012, 0.6, 10);
    }

    // Always dry, never a safety car
    public EventRules off(){
        return new EventRules(0, rainAllRace, rainArrives, heavyRain, dampRisk, wetRisk, dampPace, wetPace, 0, roadCaution, ovalCaution, streetCaution, wetCaution, ovalFollowUp, cautionKm, cautionPace,
            redFlag, stormStop, gapKept, cautionStop, slickOnDamp, slickOnWet, interOnDry, interOnWet, wetOnDry, wetOnDamp, dampSkill, minLaps);
    }

    // How much likelier retiring is in this weather
    public double riskFactor(RaceConditions conditions, int totalLaps){
        return !conditions.isWet() ? 1 : 1 + dampRisk * conditions.share(RaceConditions.Sky.DAMP, totalLaps) + wetRisk * conditions.share(RaceConditions.Sky.WET, totalLaps);
    }

    // How much longer the race takes
    public double timeFactor(RaceConditions conditions, int totalLaps){
        double behind = conditions.cautions().stream().filter(c -> !c.red()).mapToInt(c -> c.to() - c.from() + 1).sum() / (double) totalLaps;
        return 1 + (cautionPace - 1) * behind + dampPace * conditions.share(RaceConditions.Sky.DAMP, totalLaps) + wetPace * conditions.share(RaceConditions.Sky.WET, totalLaps);
    }

    // The share of a lap lost on tyres made for a track this wet (0 slicks, 1 intermediates, 2 wets)
    public double wrongTyre(int wetness, RaceConditions.Sky sky){
        return switch(sky){
            case DRY -> wetness == 0 ? 0 : wetness == 1 ? interOnDry : wetOnDry;
            case DAMP -> wetness == 0 ? slickOnDamp : wetness == 1 ? 0 : wetOnDamp;
            case WET -> wetness == 0 ? slickOnWet : wetness == 1 ? interOnWet : 0;
        };
    }

    public double skillShare(RaceConditions.Sky sky){
        return sky == RaceConditions.Sky.DRY ? 0 : sky == RaceConditions.Sky.DAMP ? dampSkill : 1;
    }
}
