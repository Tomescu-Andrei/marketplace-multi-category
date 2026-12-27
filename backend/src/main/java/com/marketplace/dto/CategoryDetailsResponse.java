package com.marketplace.dto;

import java.util.List;
import java.util.Map;

public record CategoryDetailsResponse(Long id, String name, String slug, Long parentId,
                                      List<CategoryAttributeResponse> attributes,
                                      Map<String, List<String>> suggestions) {
}
