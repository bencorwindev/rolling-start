package io.rollingstart;

public enum Nationality {
    ARG("Argentina"),
    AUS("Australia"),
    AUT("Austria"),
    AZE("Azerbaijan"),
    BEL("Belgium"),
    BHR("Bahrain"),
    BRA("Brazil"),
    CAN("Canada"),
    CHN("China"),
    DNK("Denmark"),
    FIN("Finland"),
    FRA("France"),
    DEU("Germany"),
    HUN("Hungary"),    
    IND("India"),
    ITA("Italy"),
    JPN("Japan"),
    MAR("Morocco"),
    MYS("Malaysia"),
    MEX("Mexico"),
    MCO("Monaco"),
    NLD("Netherlands"),
    NZL("New Zealand"),
    POL("Poland"),        // 2.1
    PRT("Portugal"),
    QAT("Qatar"),
    RUS("Russia"),
    SAU("Saudi Arabia"),
    SMR("San Marino"),    // 2.1
    SGP("Singapore"),
    ZAF("South Africa"),
    KOR("South Korea"),
    ESP("Spain"),
    SWE("Sweden"),
    CHE("Switzerland"),
    TUR("Turkey"),
    GBR("Great Britain"),
    ARE("United Arab Emirates"),
    USA("United States of America");
    private final String displayName;
    Nationality(String displayName){
        this.displayName = displayName;
    }
    public String getDisplayName(){
        return displayName;
    }
}
