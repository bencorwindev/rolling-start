package io.rollingstart;

import java.math.BigDecimal;
import java.math.RoundingMode;

// Distances are stored in whole metres, entered and displayed in kilometres (or miles, for race lengths).
public final class Distances {
    private Distances(){}

    // Converts a kilometre input to whole metres, rounding half up (5.3035 km -> 5304 m)
    public static int kmToMetres(double km){
        if(!Double.isFinite(km))
            throw new IllegalArgumentException("Distance must be a number");
        BigDecimal metres = BigDecimal.valueOf(km).movePointRight(3).setScale(0, RoundingMode.HALF_UP);
        if(metres.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) > 0)
            throw new IllegalArgumentException("Distance is too large");
        return metres.intValue();
    }

    // Formats metres as kilometres without trailing zeros (4500 -> "4.5 km", 305000 -> "305 km")
    public static String formatKm(int metres){
        return BigDecimal.valueOf(metres).movePointLeft(3).stripTrailingZeros().toPlainString() + " km";
    }

    public static final double METRES_PER_MILE = 1609.344;

    // Converts a mile input to whole metres, to the nearest metre (500 miles -> 804672 m)
    public static int milesToMetres(double miles){
        if(!Double.isFinite(miles))
            throw new IllegalArgumentException("Distance must be a number");
        return kmToMetres(BigDecimal.valueOf(miles).multiply(BigDecimal.valueOf(METRES_PER_MILE)).movePointLeft(3).doubleValue());
    }

    // Formats metres as miles to two decimals without trailing zeros (804672 -> "500 miles", 643738 -> "400 miles")
    public static String formatMiles(int metres){
        String miles = BigDecimal.valueOf(metres).divide(BigDecimal.valueOf(METRES_PER_MILE), 2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
        return miles + (miles.equals("1") ? " mile" : " miles");
    }
}
