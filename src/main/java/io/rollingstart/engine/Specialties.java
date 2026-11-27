package io.rollingstart.engine;

import io.rollingstart.DiceRoller;
import io.rollingstart.ProgressionRules;
import io.rollingstart.TrackAdjustments;
import java.util.List;

// Rolls a car's track adjustments, favoring balanced cars: oval and street are each
// drawn with the weights for 0, ±0.1, ±0.2 and ±0.3, and a pair that would push
// the road adjustment past ±0.3 is rolled again. Shared by specialty rerolls and
// the team generator.
public final class Specialties {
    private Specialties(){}

    public static TrackAdjustments roll(DiceRoller dice, ProgressionRules rules){
        while(true){
            double oval = adjustment(dice, rules.specialtyWeights());
            double street = adjustment(dice, rules.specialtyWeights());
            if(Math.round(Math.abs(oval + street) * 10) <= 3)
                return new TrackAdjustments(oval, street);
        }
    }

    // Values -0.3 to 0.3; weights[i] applies to both +i/10 and -i/10
    private static double adjustment(DiceRoller dice, List<Integer> weights){
        int total = weights.get(0);
        for(int i = 1; i < weights.size(); i++)
            total += 2 * weights.get(i);
        int roll = dice.roll(total);
        if(roll <= weights.get(0))
            return 0;
        roll -= weights.get(0);
        for(int i = 1; i < weights.size(); i++){
            if(roll <= weights.get(i))
                return i / 10.0;
            roll -= weights.get(i);
            if(roll <= weights.get(i))
                return -i / 10.0;
            roll -= weights.get(i);
        }
        throw new IllegalStateException("Roll out of range");   // unreachable
    }
}
