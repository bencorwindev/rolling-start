package io.rollingstart;

// A value that applies from fromAge until the next band's fromAge
public record AgeBand(int fromAge, double value) {
    public AgeBand {
        if(fromAge < 0)
            throw new IllegalArgumentException("Age must not be negative");
    }

    // The value for an age from bands in rising order; the first band covers anything below it
    static double lookup(java.util.List<AgeBand> bands, int age){
        double value = bands.get(0).value();
        for(AgeBand band : bands)
            if(age >= band.fromAge())
                value = band.value();
        return value;
    }

    static java.util.List<AgeBand> checked(java.util.List<AgeBand> bands, String label){
        if(bands == null || bands.isEmpty())
            throw new IllegalArgumentException(label + " must not be empty");
        for(int i = 0; i < bands.size(); i++){
            if(bands.get(i) == null)
                throw new IllegalArgumentException(label + " cannot contain null values");
            if(i > 0 && bands.get(i).fromAge() <= bands.get(i - 1).fromAge())
                throw new IllegalArgumentException(label + " must be in rising age order");
        }
        return java.util.List.copyOf(bands);
    }
}
