// NumDetect API example: single, bulk.
// .NET 8:  export NUMDETECT_API_KEY=YOUR_API_KEY && MODE=single dotnet run
// Environment: MODE, PRODUCTS, INPUT, COUNTRY, FILE, HEADER, JOB_ID, OUTPUT, API_BASE_URL.
using System.Net.Http.Headers;
using System.Text;
using System.Text.Json;

static string Env(string name, string fallback) => Environment.GetEnvironmentVariable(name) ?? fallback;

var baseUrl = Env("API_BASE_URL", "https://api.numdetect.com").TrimEnd('/') + "/api/v1";
var key = Env("NUMDETECT_API_KEY", "");
if (key == "") { Console.Error.WriteLine("Set NUMDETECT_API_KEY first."); return 1; }
var defaultProducts = new Dictionary<string, string> { ["single"] = "threads", ["bulk"] = "threads" };
var mode = Env("MODE", "single");
if (!defaultProducts.ContainsKey(mode)) { Console.Error.WriteLine("MODE must be one of: " + string.Join(", ", defaultProducts.Keys)); return 1; }
var products = Env("PRODUCTS", defaultProducts[mode]);

using var http = new HttpClient { Timeout = TimeSpan.FromSeconds(90) };

async Task<JsonElement> Send(HttpRequestMessage req)
{
    req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", key);
    using var resp = await http.SendAsync(req);
    var text = await resp.Content.ReadAsStringAsync();
    if (!resp.IsSuccessStatusCode) throw new Exception($"HTTP {(int)resp.StatusCode}: {text}");
    return JsonDocument.Parse(text).RootElement.Clone();
}

if (mode == "single")
{
    var value = Env("INPUT", "+12025550101");
    var body = new Dictionary<string, object> { [value.Contains('@') ? "email" : "phone"] = value, ["products"] = products.Split(',') };
    var country = Env("COUNTRY", "");
    if (country != "") body["country"] = country;
    var check = await Send(new HttpRequestMessage(HttpMethod.Post, baseUrl + "/checks")
    {
        Content = new StringContent(JsonSerializer.Serialize(body), Encoding.UTF8, "application/json"),
    });
    // results are sorted by product_id; fields is present only when status is "success"
    foreach (var r in check.GetProperty("results").EnumerateArray())
    {
        var fields = r.TryGetProperty("fields", out var f) ? f.GetRawText() : "null";
        Console.WriteLine($"{r.GetProperty("product_id").GetString()} {r.GetProperty("status").GetString()} {fields}");
    }
    return 0;
}

var jobId = Env("JOB_ID", "");
if (jobId == "")
{
    var path = Env("FILE", "../numbers.csv");
    var form = new MultipartFormDataContent
    {
        { new StringContent(products), "products" },
        { new StringContent(Env("HEADER", "true")), "header" },
    };
    var country = Env("COUNTRY", "");
    if (country != "") form.Add(new StringContent(country), "country");
    var content = new ByteArrayContent(File.ReadAllBytes(path));
    content.Headers.ContentType = new MediaTypeHeaderValue("text/csv");
    form.Add(content, "file", Path.GetFileName(path));
    jobId = (await Send(new HttpRequestMessage(HttpMethod.Post, baseUrl + "/bulk-jobs") { Content = form })).GetProperty("id").GetString()!;
    Console.Error.WriteLine($"job id: {jobId}");
}
JsonElement job;
while (true)
{
    job = await Send(new HttpRequestMessage(HttpMethod.Get, $"{baseUrl}/bulk-jobs/{jobId}"));
    var status = job.GetProperty("status").GetString();
    Console.Error.WriteLine($"status: {status}");
    if (status != "running") break;
    await Task.Delay(TimeSpan.FromSeconds(60)); // or use the bulk_job.finished webhook
}
if (!job.TryGetProperty("result_url", out var url)) { Console.Error.WriteLine("Job ended without a result file."); return 1; }
var output = Env("OUTPUT", "result.csv");
await File.WriteAllBytesAsync(output, await http.GetByteArrayAsync(url.GetString())); // no key needed; valid 10 minutes
Console.WriteLine($"saved {output}");
return 0;
