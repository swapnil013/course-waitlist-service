package com.example.waitlist.service;

import java.util.List;

/** Read-only view of the offering at one moment. */
public record OfferingSnapshot(
        String code,
        int capacity,
        int seatsAvailable,
        List<String> enrolled,
        List<String> waitlist) {
}
