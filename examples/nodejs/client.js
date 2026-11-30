// NumDetect API example: single, bulk.
// Node.js 18+ (built-in fetch, FormData, Blob). No dependencies.
//   export NUMDETECT_API_KEY=YOUR_API_KEY
//   MODE=single node client.js
// Environment: MODE, PRODUCTS, INPUT, COUNTRY, FILE, HEADER, JOB_ID, OUTPUT, API_BASE_URL.
import { readFile, writeFile } from "node:fs/promises";
import { basename } from "node:path";

const BASE = (process.env.API_BASE_URL || "https://api.numdetect.com").replace(/\/$/, "") + "/api/v1";
const KEY = process.env.NUMDETECT_API_KEY || "";
const MODE = process.env.MODE || "single";
const DEFAULT_PRODUCTS = {single: "threads", bulk: "threads"};

async function call(method, path, { json, form } = {}) {
  const headers = { Authorization: `Bearer ${KEY}` };
  let body;
  if (json) {
    headers["Content-Type"] = "application/json";
    body = JSON.stringify(json);
  } else if (form) {
    body = form;
  }
  const res = await fetch(BASE + path, { method, headers, body, signal: AbortSignal.timeout(90_000) });
  const payload = await res.json();
  if (!res.ok) {
    const e = payload.error || {};
    throw new Error(`HTTP ${res.status}: ${e.code} ${e.message} (request_id ${e.request_id})`);
  }
  return payload;
}

async function main() {
  if (!KEY) throw new Error("Set NUMDETECT_API_KEY first.");
  if (!(MODE in DEFAULT_PRODUCTS)) throw new Error(`MODE must be one of: ${Object.keys(DEFAULT_PRODUCTS).join(", ")}`);
  const products = process.env.PRODUCTS || DEFAULT_PRODUCTS[MODE];
  if (MODE === "single") {
    const value = process.env.INPUT || "+12025550101";
    const body = { [value.includes("@") ? "email" : "phone"]: value, products: products.split(",") };
    if (process.env.COUNTRY) body.country = process.env.COUNTRY;
    const check = await call("POST", "/checks", { json: body });
    // results are sorted by product_id; fields is present only when status is "success"
    for (const r of check.results) console.log(r.product_id, r.status, JSON.stringify(r.fields ?? null));
    return;
  }
  let jobId = process.env.JOB_ID;
  if (!jobId) {
    const path = process.env.FILE || "../numbers.csv";
    const form = new FormData();
    form.append("products", products);
    form.append("header", process.env.HEADER || "true");
    if (process.env.COUNTRY) form.append("country", process.env.COUNTRY);
    form.append("file", new Blob([await readFile(path)]), basename(path));
    jobId = (await call("POST", "/bulk-jobs", { form })).id;
    console.error("job id:", jobId);
  }
  let job;
  for (;;) {
    job = await call("GET", `/bulk-jobs/${jobId}`);
    console.error("status:", job.status);
    if (job.status !== "running") break;
    await new Promise((r) => setTimeout(r, 60_000)); // or use the bulk_job.finished webhook
  }
  if (!job.result_ready) throw new Error(`Job ended with status ${job.status} and no result file.`);
  const output = process.env.OUTPUT || "result.csv";
  const file = await fetch(job.result_url); // the link needs no key and works for 10 minutes
  await writeFile(output, Buffer.from(await file.arrayBuffer()));
  console.log(`saved ${output}`);
  for (const t of job.tasks || []) console.log(t.product_id, t.country, t.status, JSON.stringify(t.true_counts ?? null));
}

main().catch((err) => {
  console.error(err.message);
  process.exit(1);
});
