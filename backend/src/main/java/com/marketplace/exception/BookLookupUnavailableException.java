package com.marketplace.exception;

public class BookLookupUnavailableException extends RuntimeException {
    public BookLookupUnavailableException() {
        super("Open Library is temporarily unavailable. Try again later or enter the book details manually.");
    }
}
