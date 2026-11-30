# Threads Account Checker API | NumDetect

Check whether a phone number has a Threads account with the NumDetect API: one input in real time, or a whole list as a bulk job that returns one result file. This is the official NumDetect example repository, with runnable clients in seven languages.

- **API documentation:** https://numdetect.com/docs/
- **API base URL:** `https://api.numdetect.com`
- **Authentication:** `Authorization: Bearer <key>`
- **Get an API key:** https://dashboard.numdetect.com/register?utm_source=github&utm_medium=referral&utm_campaign=numdetect_threads-account-checker-api
- **Pricing:** https://numdetect.com/pricing/

## Products in this repository

| Product | Product ID | Input | Single check | Answer fields | Product page |
|---|---|---|---|---|---|
| Threads | `threads` | phone number (E.164) | Yes | `registered` | https://numdetect.com/products/threads/ |

| Product ID | Bulk minimum per country group |
|---|---|
| `threads` | 500 |

Read `GET /api/v1/products` before relying on these lists: it returns the products on sale now, their fields, prices and bulk minimums.

## Single check — `POST /api/v1/checks`

Send one phone number (with its `+` country code) or one email address and the product IDs to check. The request waits until every product answers (up to about 45 seconds).

```bash
curl --fail-with-body -sS -X POST "https://api.numdetect.com/api/v1/checks" \
  -H "Authorization: Bearer $NUMDETECT_API_KEY" \
  -H 'Content-Type: application/json' \
  -d '{"phone": "+12025550101", "products": ["threads"]}'
```

Response (excerpt):

```json
{
  "id": "10000000-0000-4000-8000-000000000001",
  "input_kind": "phone",
  "input": "+12025550101",
  "country": "US",
  "source": "api",
  "results": [
    {
      "product_id": "threads",
      "status": "success",
      "fields": {
        "registered": true
      }
    }
  ]
}
```

- `results` are sorted by `product_id`, not request order.
- `status` is `success` (answer in `fields`, charged), `unknown` (no definite answer, free, never read as false) or `failed` (could not be reached, free).
- For a number without a `+` country code, add `"country": "GB"` (ISO code).

## Bulk check — `POST /api/v1/bulk-jobs`

Upload a UTF-8 CSV or text file (up to 100 MB and 1,000,000 rows). Phone lists can mix countries: each row is grouped by its own country code, and rows without one use `country`. Other columns are kept in the result file.

```bash
curl --fail-with-body -sS -X POST "https://api.numdetect.com/api/v1/bulk-jobs" \
  -H "Authorization: Bearer $NUMDETECT_API_KEY" \
  -F "file=@numbers.csv" \
  -F "products=threads" \
  -F "header=true"
```

- `column` picks the 0-based column holding the inputs (default 0); `header=true` skips the first row.
- `max_cost` (USD micros) refuses the job if it would cost more; nothing is charged then.
- A submitted job cannot be cancelled. Each country × product group is held at max(valid unique rows, bulk minimum) × the bulk price and charged in full when it completes, unknown rows included; a group that fails or does not finish within 24 hours is refunded. Invalid and duplicate rows, and unsupported countries, are free.

### Follow the job and download the result

```bash
curl --fail-with-body -sS "https://api.numdetect.com/api/v1/bulk-jobs/$JOB_ID" \
  -H "Authorization: Bearer $NUMDETECT_API_KEY"
```

- Poll every minute or two while `status` is `running`, or set a webhook on the account settings page and wait for `bulk_job.finished` (verify the `webhook-signature` header).
- When `result_ready` is true the job includes `result_url`, a key-free download link valid for 10 minutes; read the job again for a fresh link.
- Each group in `tasks` reports `status_counts` and `true_counts`.

`result.csv` keeps every original row and column in order and adds `numdetect_status` (`valid`, `duplicate` or `invalid`), `numdetect_country`, then for each product a `<product>.status` column (`success`, `unknown`, `failed` or `unsupported`) followed by one `<product>.<field>` column per answer field:

```csv
phone,numdetect_status,numdetect_country,threads.status,threads.registered
```

## Answer fields

| Field | Type | Meaning |
|---|---|---|
| `registered` | boolean | true when an account was found, false when none. |

Estimated attributes come from the public picture and are not verified facts about a person.

## Errors and limits

Errors use `{"error": {"code", "message", "request_id"}}`. Match the stable `code` and include `request_id` when you contact support.

| HTTP | Code | What to do |
|---|---|---|
| 400 | `invalid_request` | Fix the named field, the JSON or form syntax or the input format. |
| 401 | `unauthorized` | Send a valid key that has not been deleted. |
| 403 | `forbidden` | Dashboard-only action, or the account is disabled. |
| 404 | `not_found` | Check the ID; only your own checks and jobs can be read. |
| 409 | `insufficient_balance` / `max_cost_exceeded` | Top up, or raise `max_cost`. |
| 409 | `product_not_supported` | Read the catalog: off sale, or not for this input. |
| 429 | `rate_limited` | At most 5 single checks run at once per account; wait and retry. |
| 500 | `internal_error` | Retry later; send `request_id` to support if it persists. |
| 503 | `unavailable` / `dependency_unavailable` | Temporarily unavailable; nothing was charged. |

`GET /api/v1/balance` returns `balance`, `held` and `available` in USD micros (1,000,000 = USD 1).

## Runnable examples in seven languages

Every client reads `NUMDETECT_API_KEY` and supports `MODE` = `single`, `bulk`.

| Language | Folder | Run |
|---|---|---|
| Python | [`examples/python`](examples/python) | `python3 client.py` |
| Node.js | [`examples/nodejs`](examples/nodejs) | `node client.js` |
| Go | [`examples/go`](examples/go) | `go run .` |
| Java | [`examples/java`](examples/java) | `java Client.java` |
| C# | [`examples/csharp`](examples/csharp) | `dotnet run` |
| PHP | [`examples/php`](examples/php) | `php client.php` |
| Shell / curl | [`examples/shell`](examples/shell) | `./client.sh` |

`examples/numbers.csv` hold reserved example inputs that only show the file format. Use your own authorized list.

## Official resources and responsible use

- Documentation: https://numdetect.com/docs/
- Registration: https://dashboard.numdetect.com/register?utm_source=github&utm_medium=referral&utm_campaign=numdetect_threads-account-checker-api
- Pricing: https://numdetect.com/pricing/
- OpenAPI contract: [`openapi.yaml`](openapi.yaml) · Machine-readable facts: [`product.json`](product.json) · [`llms.txt`](llms.txt)
- License: [MIT](LICENSE) for the sample code

A result is an account signal at the time of checking; it does not establish identity, consent or message delivery. Process only inputs you are authorized to check. Threads and related marks belong to their owners; NumDetect is an independent service and names platforms descriptively.

---

*Last reviewed: 2026-11-30 · Maintained by NumDetect.*
