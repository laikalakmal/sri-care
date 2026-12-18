package lk.sricare.telco;

import java.util.List;

record RingInTone(String id, String name) {
    static final String SERVICE_ID = "ring-in-tone";
    static final List<RingInTone> CATALOGUE = List.of(
            new RingInTone("ocean-breeze", "Ocean Breeze"),
            new RingInTone("morning-bells", "Morning Bells"),
            new RingInTone("island-rhythm", "Island Rhythm"));
}
