package io.rollingstart;

// 2.0: the chance of rain on a race day in each country, for tracks without a chance of their own
final class Climate {
    private Climate(){}

    static double rainChance(Nationality country){
        return switch(country){
            case BHR, QAT, SAU, ARE -> 0.01;
            case MAR, AZE -> 0.06;
            case ESP, MCO -> 0.08;
            case AUS, IND, MEX, TUR -> 0.10;
            case ITA, PRT, SMR, USA, ZAF -> 0.12;
            case ARG, CHN, HUN -> 0.15;
            case CAN, FRA, RUS, SWE -> 0.18;
            case AUT, CHE, DEU, DNK, FIN, KOR, POL -> 0.20;
            case NLD, NZL -> 0.22;
            case BEL, BRA, GBR, JPN -> 0.25;
            case MYS, SGP -> 0.30;
        };
    }
}
