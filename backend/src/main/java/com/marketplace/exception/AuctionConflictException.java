package com.marketplace.exception;

public class AuctionConflictException extends RuntimeException {
    public AuctionConflictException(String message) { super(message); }
}
