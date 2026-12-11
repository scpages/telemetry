package io.sctelemetry.core.model;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Root object serialised to / from data.json. Compatible with the Node.js format. */
public class StoreData {
    public Map<String, User> users = new LinkedHashMap<>();
    public Map<String, Source> sources = new LinkedHashMap<>();
    public Map<String, Group> groups = new LinkedHashMap<>();
    public Map<String, List<String>> members = new LinkedHashMap<>();
}
