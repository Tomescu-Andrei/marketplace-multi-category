package com.marketplace.dto;

import java.math.BigDecimal;

public record SpecificationFilter(String code, String text, Boolean flag, BigDecimal minimum, BigDecimal maximum) {}
