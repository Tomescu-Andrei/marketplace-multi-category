package com.marketplace.model;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Evaluates handheld-v1 and returns normalized_used_price. */
public final class HandheldPriceModel {
    private interface Feature { double encode(Map<String, String> row); }
    private interface Node { double predict(double[] features); }
    private final Feature[] features;
    private final Node[] trees;

    private HandheldPriceModel(Feature[] features, Node[] trees) {
        this.features = features;
        this.trees = trees;
    }

    public static HandheldPriceModel load(InputStream input) throws IOException {
        try (var reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            if (!"handheld-forest-v1\tnormalized_used_price".equals(reader.readLine()))
                throw new IOException("Unexpected model version or target");
            Feature[] features = new Feature[count(reader, "features")];
            for (int i = 0; i < features.length; i++) {
                String[] spec = fields(reader);
                String key = spec[1];
                features[i] = switch (spec[0]) {
                    case "eq" -> row -> spec[2].equals(row.get(key)) ? 1 : 0;
                    case "num" -> numeric(key, Double.parseDouble(spec[2]),
                            Double.parseDouble(spec[3]), Double.parseDouble(spec[4]));
                    default -> throw new IOException("Unknown feature " + key);
                };
            }
            Node[] trees = new Node[count(reader, "trees")];
            for (int i = 0; i < trees.length; i++) trees[i] = readNode(reader);
            if (reader.readLine() != null) throw new IOException("Unexpected trailing model data");
            return new HandheldPriceModel(features, trees);
        }
    }

    private static String[] fields(BufferedReader reader) throws IOException {
        String line = reader.readLine();
        if (line == null) throw new EOFException("Incomplete model");
        return line.split("\t", -1);
    }

    private static int count(BufferedReader reader, String label) throws IOException {
        String[] parts = fields(reader);
        if (!parts[0].equals(label)) throw new IOException("Expected " + label);
        return Integer.parseInt(parts[1]);
    }

    private static Feature numeric(String key, double median, double mean, double scale) {
        return row -> {
            String raw = row.get(key);
            double value = raw == null || raw.isBlank() ? median : Double.parseDouble(raw);
            if (!Double.isFinite(value)) throw new IllegalArgumentException("Invalid " + key);
            return (value - mean) / scale;
        };
    }

    private static Node readNode(BufferedReader reader) throws IOException {
        String[] parts = fields(reader);
        if (parts[0].equals("leaf")) {
            double value = Double.parseDouble(parts[1]);
            return x -> value;
        }
        if (!parts[0].equals("split")) throw new IOException("Unknown tree node");
        int column = Integer.parseInt(parts[1]);
        double threshold = Double.parseDouble(parts[2]);
        Node left = readNode(reader);
        Node right = readNode(reader);
        return x -> (x[column] <= threshold ? left : right).predict(x);
    }

    public double predict(Map<String, String> row) {
        double[] x = new double[features.length];
        for (int i = 0; i < x.length; i++) x[i] = features[i].encode(row);
        double total = 0;
        for (Node tree : trees) total += tree.predict(x);
        return total / trees.length;
    }
}
