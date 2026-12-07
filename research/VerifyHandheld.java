import com.marketplace.model.HandheldPriceModel;
import java.nio.file.*;
import java.util.HashMap;

class VerifyHandheld {
    public static void main(String[] args) throws Exception {
        var model = HandheldPriceModel.load(Files.newInputStream(Path.of(args[0])));
        int cases = 0;
        double maximum = 0;
        try (var reader = Files.newBufferedReader(Path.of(args[1]))) {
            var keys = reader.readLine().split("\t");
            String line;
            while ((line = reader.readLine()) != null) {
                var values = line.split("\t", -1);
                var row = new HashMap<String, String>();
                for (int i = 0; i < keys.length - 1; i++) row.put(keys[i], values[i]);
                double expected = Double.parseDouble(values[keys.length - 1]);
                double error = Math.abs(expected - model.predict(row));
                if (!(error <= 1e-6 + 1e-4 * Math.abs(expected)))
                    throw new AssertionError("Parity failed at case " + (cases + 1));
                maximum = Math.max(maximum, error);
                cases++;
            }
        }
        if (cases == 0) throw new AssertionError("No parity cases");
        System.out.println("Cases: " + cases + ", maximum absolute difference: " + maximum);
    }
}
