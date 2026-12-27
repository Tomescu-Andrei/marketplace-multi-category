package com.marketplace.dto;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;

public record PcPartProduct(String name, Map<String, JsonNode> attributes) {}
