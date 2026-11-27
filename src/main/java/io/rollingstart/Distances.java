package io.rollingstart;

import java.math.BigDecimal;
import java.math.RoundingMode;

// Distances are stored in whole metres, entered and displayed in kilometres.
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
}
