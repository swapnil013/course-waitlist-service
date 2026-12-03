package com.example.waitlist.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;

class OfferingPropertiesTest {

    @Test
    void prerequisiteCodesAreTrimmedAndUpperCased() {
        OfferingProperties offering = new OfferingProperties("CS201", 3, List.of(" cs101 ", "Ma100"));

        assertEquals(List.of("CS101", "MA100"), offering.prerequisites());
    }

    @Test
    void missingPrerequisitesMeansNone() {
        assertEquals(List.of(), new OfferingProperties("CS201", 3, null).prerequisites());
    }

    @Test
    void rejectsBlankCodeAndNonPositiveCapacity() {
        assertThrows(IllegalArgumentException.class, () -> new OfferingProperties(" ", 3, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new OfferingProperties("CS201", 0, List.of()));
    }
}
