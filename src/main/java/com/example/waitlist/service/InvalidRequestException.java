package com.example.waitlist.service;

/** The caller sent something unusable (blank id, null list). Maps to HTTP 400. */
public class InvalidRequestException extends RuntimeException {

    public InvalidRequestException(String message) {
        super(message);
    }
}
