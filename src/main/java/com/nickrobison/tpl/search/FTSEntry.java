package com.nickrobison.tpl.search;

import java.util.Map;
import java.util.UUID;

public record FTSEntry(UUID id, Map<String, String> tags, String content) {
}
