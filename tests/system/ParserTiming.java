import com.settleguard.imports.CsvImportParser;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public class ParserTiming {
    public static void main(String[] args) throws Exception {
        var parser = new CsvImportParser();
        for (int size : new int[] {1_000, 5_000, 10_000}) {
            var csv = new StringBuilder("reference,gross_amount,currency,payment_status,occurred_at\n");
            for (int index = 0; index < size; index++) {
                csv.append("P").append(index).append(",100.00,INR,CAPTURED,2026-12-14T00:00:00Z\n");
            }
            byte[] bytes = csv.toString().getBytes(StandardCharsets.UTF_8);
            parser.parseInternal(new ByteArrayInputStream(bytes), "parser-benchmark.csv");
            double[] milliseconds = new double[3];
            for (int repetition = 0; repetition < milliseconds.length; repetition++) {
                long started = System.nanoTime();
                parser.parseInternal(new ByteArrayInputStream(bytes), "parser-benchmark.csv");
                milliseconds[repetition] = (System.nanoTime() - started) / 1_000_000.0;
            }
            Arrays.sort(milliseconds);
            System.out.printf("PARSER rows=%d bytes=%d median=%.2f min=%.2f max=%.2f%n",
                    size, bytes.length, milliseconds[1], milliseconds[0], milliseconds[2]);
        }
    }
}
