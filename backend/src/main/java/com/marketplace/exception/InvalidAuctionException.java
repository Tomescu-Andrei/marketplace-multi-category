package com.marketplace.exception;

public class InvalidAuctionException extends RuntimeException {
    private final String field;
    public InvalidAuctionException(String field, String message) { super(message); this.field = field; }
    public String getField() { return field; }
}
