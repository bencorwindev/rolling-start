package io.rollingstart;

// 2.0: the parts a team builds itself, each from 0 to 3 to the thousandth. CarRules turns
// them (and the team's powertrain) into the car's rating, track strengths and breakdown odds.
public record CarParts(double aerodynamics, double chassis, double reliability) {
    public static final double MIN = 0, MAX = 3;

    public CarParts {
        aerodynamics = checked(aerodynamics);
        chassis = checked(chassis);
        reliability = checked(reliability);
    }

    private static double checked(double part){
        if(!(part >= MIN && part <= MAX))
            throw new IllegalArgumentException("Car parts must be between 0 and 3, inclusive");
        return Math.round(part * 1000.0) / 1000.0;
    }

    public static double clamp(double part){
        return Math.max(MIN, Math.min(MAX, part));
    }
}
