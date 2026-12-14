package io.rollingstart;

import java.util.List;

// 2.0: the people who own organizations. Amounts are multiples of an organization's debt
// threshold (the sum of its teams'), so they fit every tier.
//
// First owners are firstAge to lastAge years old. Retirement chances rise from retirementAge to
// certain at lastRetirementAge, slowly at first. An heir takes over with heirChance and shares
// the style with sameStyleChance; otherwise the organization is sold.
// Below its debt threshold, an owner puts in their own money with the chance in rescueChances
// (by style) if they can bring the balance back to zero; if not, the organization finds a buyer
// with distressSaleChance. Anyone else gets an offer with offerChance, or titleOfferChance after
// a title, once they've owned it for minSeasons.
// After a profit that leaves more than withdrawalFloor, an owner takes the share of it in
// withdrawalShares (by style), never more than maxWithdrawal.
// Prices: basePrice plus the balance if it's positive, or distressPrice in a distress sale.
// New owners have up to fortune of their own beside what they paid. A former driver's fortune is
// savedSalary of everything they earned; one who can afford it buys or founds an organization
// with formerDriverChance, if they're under retirementAge.
public record OwnerRules(
        int firstAge,
        int lastAge,
        int retirementAge,
        int lastRetirementAge,
        double heirChance,
        double sameStyleChance,
        List<Double> rescueChances,
        double distressSaleChance,
        double offerChance,
        double titleOfferChance,
        int minSeasons,
        List<Double> withdrawalShares,
        double withdrawalFloor,
        double maxWithdrawal,
        double basePrice,
        double distressPrice,
        double fortune,
        double savedSalary,
        double formerDriverChance) {

    public static final int ADULT = 18;

    public OwnerRules {
        if(firstAge < ADULT || lastAge < firstAge || retirementAge <= ADULT || lastRetirementAge <= retirementAge || lastAge >= lastRetirementAge || minSeasons < 0)
            throw new IllegalArgumentException("Owner ages are out of range");
        for(double chance : new double[]{heirChance, sameStyleChance, distressSaleChance, offerChance, titleOfferChance, maxWithdrawal, savedSalary, formerDriverChance})
            if(!(chance >= 0 && chance <= 1))
                throw new IllegalArgumentException("Owner chances and shares must be from 0 to 1");
        rescueChances = byStyle(rescueChances);
        withdrawalShares = byStyle(withdrawalShares);
        if(!(withdrawalFloor >= 0 && basePrice >= 0 && distressPrice >= 0 && fortune >= 0))
            throw new IllegalArgumentException("Owner amounts must not be negative");
    }

    private static List<Double> byStyle(List<Double> values){
        if(values == null || values.size() != ManagementStyle.values().length || values.stream().anyMatch(v -> v == null || !(v >= 0 && v <= 1)))
            throw new IllegalArgumentException("Owner values by style need " + ManagementStyle.values().length + " values from 0 to 1");
        return List.copyOf(values);
    }

    public static OwnerRules defaults(){
        return new OwnerRules(35, 70, 65, 85, 0.5, 0.5,
            List.of(0.4, 0.5, 0.6, 0.6, 0.5, 0.3, 0.1, 0.0), 0.25,   // a Reckless owner has often spent it all already
            0.005, 0.03, 3,
            List.of(0.0, 0.05, 0.05, 0.10, 0.10, 0.15, 0.25, 0.35), 2.0, 0.5,
            2.0, 0.1, 2.0, 0.3, 0.25);
    }

    // The chance of retiring before a season, at the age the owner will be then
    public double retirementChance(int age){
        if(age < retirementAge)
            return 0;
        double along = Math.min(1, (age - retirementAge + 1.0) / (lastRetirementAge - retirementAge + 1));
        return along * along;
    }
    public double rescueChance(ManagementStyle style){
        return rescueChances.get(style.ordinal());
    }
    public double withdrawalShare(ManagementStyle style){
        return Math.min(maxWithdrawal, withdrawalShares.get(style.ordinal()));
    }
}
