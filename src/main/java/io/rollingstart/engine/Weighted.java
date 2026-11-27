package io.rollingstart.engine;

import io.rollingstart.DiceRoller;
import java.util.List;

// Picks an index with probability proportional to its weight, using one die roll
final class Weighted {
    private Weighted(){}

    static int pick(DiceRoller dice, List<Integer> weights){
        int total = 0;
        for(int weight : weights)
            total = Math.addExact(total, weight);
        int roll = dice.roll(total);
        for(int i = 0; i < weights.size(); i++){
            roll -= weights.get(i);
            if(roll <= 0)
                return i;
        }
        throw new IllegalStateException("Roll out of range");   // unreachable
    }

    // Two random amounts within spread either way: most results land near the center
    static double clustered(DiceRoller dice, double center, double spread){
        return center + dice.between(-spread, spread) + dice.between(-spread, spread);
    }
}
