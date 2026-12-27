package com.marketplace.dto;

public record BookMetadataResponse(String isbn, String title, String author, String publisher,
                                   Integer publicationYear, String language, Integer pageCount) {}
