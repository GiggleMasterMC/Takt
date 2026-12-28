package io.github.smolblackhole.takt.commands;

import io.github.smolblackhole.takt.config.TaktConfig.Feature;
import java.util.ArrayList;
import java.util.List;

record FeatureGroup(Feature root, List<Feature> children) {
    static List<FeatureGroup> from(List<Feature> features) {
        var groups = new ArrayList<FeatureGroup>();
        // The generated index places each group immediately before its children
        int index = 0;
        while (index < features.size()) {
            var root = features.get(index++);
            int first = index;
            while (index < features.size() && root.id().equals(features.get(index).parent())) {
                index++;
            }
            groups.add(new FeatureGroup(root, features.subList(first, index)));
        }
        return List.copyOf(groups);
    }

    String label() {
        if (children.isEmpty()) {
            return root.id();
        }
        long active = children.stream().filter(Feature::enabled).count();
        return "[" + active + "/" + children.size() + "] " + root.id();
    }
}
