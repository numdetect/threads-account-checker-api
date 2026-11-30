// NumDetect API example: single, bulk.
// Java 11+, standard library only.
//   export NUMDETECT_API_KEY=YOUR_API_KEY
//   MODE=single java Client.java
// Environment: MODE, PRODUCTS, INPUT, COUNTRY, FILE, HEADER, JOB_ID, OUTPUT, API_BASE_URL.
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Client {
    static final String BASE = env("API_BASE_URL", "https://api.numdetect.com").replaceAll("/$", "") + "/api/v1";
    static final String KEY = env("NUMDETECT_API_KEY", "");
    static final Map<String, String> DEFAULT_PRODUCTS = Map.of("single", "threads", "bulk", "threads");
    static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();

    static String env(String name, String fallback) {
        String v = System.getenv(name);
        return v == null ? fallback : v;
    }

    static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    static String send(HttpRequest.Builder builder) throws Exception {
        HttpRequest req = builder.header("Authorization", "Bearer " + KEY).timeout(Duration.ofSeconds(90)).build();
        HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() >= 300) throw new RuntimeException("HTTP " + resp.statusCode() + ": " + resp.body());
        return resp.body();
    }

    static String text(String json, String name) {
        Matcher m = Pattern.compile("\"" + name + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1) : "";
    }

    public static void main(String[] args) throws Exception {
        if (KEY.isEmpty()) throw new IllegalStateException("Set NUMDETECT_API_KEY first.");
        String mode = env("MODE", "single");
        if (!DEFAULT_PRODUCTS.containsKey(mode)) throw new IllegalArgumentException("MODE must be one of " + DEFAULT_PRODUCTS.keySet());
        String products = env("PRODUCTS", DEFAULT_PRODUCTS.get(mode));
        if (mode.equals("single")) {
            String value = env("INPUT", "+12025550101");
            List<String> ids = new ArrayList<>();
            for (String p : products.split(",")) ids.add(quote(p));
            String country = env("COUNTRY", "");
            String json = "{" + quote(value.contains("@") ? "email" : "phone") + ":" + quote(value)
                    + (country.isEmpty() ? "" : ",\"country\":" + quote(country))
                    + ",\"products\":[" + String.join(",", ids) + "]}";
            // results are sorted by product_id; fields is present only when status is "success"
            System.out.println(send(HttpRequest.newBuilder(URI.create(BASE + "/checks")).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json))));
            return;
        }
        String jobId = env("JOB_ID", "");
        if (jobId.isEmpty()) {
            Path file = Path.of(env("FILE", "../numbers.csv"));
            String boundary = UUID.randomUUID().toString().replace("-", "");
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            List<String[]> fields = new ArrayList<>();
            fields.add(new String[] {"products", products});
            fields.add(new String[] {"header", env("HEADER", "true")});
            if (!env("COUNTRY", "").isEmpty()) fields.add(new String[] {"country", env("COUNTRY", "")});
            for (String[] f : fields) {
                body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + f[0] + "\"\r\n\r\n" + f[1] + "\r\n").getBytes(StandardCharsets.UTF_8));
            }
            body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + file.getFileName()
                    + "\"\r\nContent-Type: text/csv\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            body.write(Files.readAllBytes(file));
            body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            jobId = text(send(HttpRequest.newBuilder(URI.create(BASE + "/bulk-jobs")).header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))), "id");
            System.err.println("job id: " + jobId);
        }
        String job;
        while (true) {
            job = send(HttpRequest.newBuilder(URI.create(BASE + "/bulk-jobs/" + jobId)).GET());
            String status = text(job, "status");
            System.err.println("status: " + status);
            if (!status.equals("running")) break;
            Thread.sleep(60_000); // or use the bulk_job.finished webhook
        }
        String url = text(job, "result_url").replace("\\u0026", "&");
        if (url.isEmpty()) throw new IllegalStateException("Job ended without a result file: " + job);
        Path output = Path.of(env("OUTPUT", "result.csv"));
        HTTP.send(HttpRequest.newBuilder(URI.create(url)).GET().build(), HttpResponse.BodyHandlers.ofFile(output));
        System.out.println("saved " + output);
    }
}
