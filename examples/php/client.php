<?php
// NumDetect API example: single, bulk.
// PHP 8 with the curl extension.
//   export NUMDETECT_API_KEY=YOUR_API_KEY
//   MODE=single php client.php
// Environment: MODE, PRODUCTS, INPUT, COUNTRY, FILE, HEADER, JOB_ID, OUTPUT, API_BASE_URL.

function env(string $name, string $fallback): string
{
    $v = getenv($name);
    return $v === false ? $fallback : $v;
}

$base = rtrim(env('API_BASE_URL', 'https://api.numdetect.com'), '/') . '/api/v1';
$key = env('NUMDETECT_API_KEY', '');
$defaultProducts = ['single' => 'threads', 'bulk' => 'threads'];
$mode = env('MODE', 'single');
if ($key === '') { fwrite(STDERR, "Set NUMDETECT_API_KEY first.\n"); exit(1); }
if (!isset($defaultProducts[$mode])) { fwrite(STDERR, 'MODE must be one of: ' . implode(', ', array_keys($defaultProducts)) . "\n"); exit(1); }
$products = env('PRODUCTS', $defaultProducts[$mode]);

function call(string $method, string $path, $body = null): array
{
    global $base, $key;
    $ch = curl_init($base . $path);
    $headers = ['Authorization: Bearer ' . $key];
    curl_setopt($ch, CURLOPT_CUSTOMREQUEST, $method);
    curl_setopt($ch, CURLOPT_RETURNTRANSFER, true);
    curl_setopt($ch, CURLOPT_TIMEOUT, 90);
    if (is_string($body)) {
        $headers[] = 'Content-Type: application/json';
        curl_setopt($ch, CURLOPT_POSTFIELDS, $body);
    } elseif (is_array($body)) {
        curl_setopt($ch, CURLOPT_POSTFIELDS, $body);
    }
    curl_setopt($ch, CURLOPT_HTTPHEADER, $headers);
    $raw = curl_exec($ch);
    if ($raw === false) { fwrite(STDERR, curl_error($ch) . "\n"); exit(1); }
    $status = curl_getinfo($ch, CURLINFO_HTTP_CODE);
    $payload = json_decode($raw, true);
    if ($status >= 300) {
        $e = $payload['error'] ?? [];
        fwrite(STDERR, "HTTP $status: " . ($e['code'] ?? '') . ' ' . ($e['message'] ?? '') . ' (request_id ' . ($e['request_id'] ?? '') . ")\n");
        exit(1);
    }
    return $payload;
}

if ($mode === 'single') {
    $value = env('INPUT', '+12025550101');
    $body = [str_contains($value, '@') ? 'email' : 'phone' => $value, 'products' => explode(',', $products)];
    if (env('COUNTRY', '') !== '') { $body['country'] = env('COUNTRY', ''); }
    $check = call('POST', '/checks', json_encode($body));
    // results are sorted by product_id; fields is present only when status is "success"
    foreach ($check['results'] as $r) {
        echo $r['product_id'], ' ', $r['status'], ' ', json_encode($r['fields'] ?? null), "\n";
    }
    exit(0);
}

$jobId = env('JOB_ID', '');
if ($jobId === '') {
    $form = ['products' => $products, 'header' => env('HEADER', 'true')];
    if (env('COUNTRY', '') !== '') { $form['country'] = env('COUNTRY', ''); }
    $form['file'] = new CURLFile(env('FILE', '../numbers.csv'), 'text/csv');
    $jobId = call('POST', '/bulk-jobs', $form)['id'];
    fwrite(STDERR, "job id: $jobId\n");
}
while (true) {
    $job = call('GET', '/bulk-jobs/' . rawurlencode($jobId));
    fwrite(STDERR, "status: {$job['status']}\n");
    if ($job['status'] !== 'running') { break; }
    sleep(60); // or use the bulk_job.finished webhook
}
if (empty($job['result_ready'])) { fwrite(STDERR, "Job ended with status {$job['status']} and no result file.\n"); exit(1); }
$output = env('OUTPUT', 'result.csv');
file_put_contents($output, file_get_contents($job['result_url'])); // no key needed; valid 10 minutes
echo "saved $output\n";
