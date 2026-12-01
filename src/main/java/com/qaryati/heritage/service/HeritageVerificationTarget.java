package com.qaryati.heritage.service;

import java.util.Arrays;

public enum HeritageVerificationTarget {
    VILLAGE_HISTORY("village-historical-overviews"),
    HISTORICAL_EVENT("historical-events"),
    HERITAGE_SITE("heritage-sites"),
    CULTURAL_HERITAGE("cultural-heritage");

    private final String route;

    HeritageVerificationTarget(String route) { this.route = route; }
    public String route() { return route; }

    public static HeritageVerificationTarget fromRoute(String route) {
        return Arrays.stream(values()).filter(value -> value.route.equals(route)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unsupported Heritage verification target"));
    }
}
