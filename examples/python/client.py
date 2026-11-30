"""NumDetect API example: single, bulk.

Usage:
  export NUMDETECT_API_KEY=YOUR_API_KEY
  MODE=single python3 client.py

Environment: MODE (single, bulk), PRODUCTS (comma separated product IDs), INPUT
(phone with + country code, or email), COUNTRY, FILE, HEADER, JOB_ID (resume),
OUTPUT, API_BASE_URL. Only the Python standard library is used.
"""
import json
import os
import sys
import time
import urllib.error
import urllib.request
import uuid

BASE = os.environ.get("API_BASE_URL", "https://api.numdetect.com").rstrip("/") + "/api/v1"
KEY = os.environ.get("NUMDETECT_API_KEY", "")
MODE = os.environ.get("MODE", "single")
DEFAULT_PRODUCTS = {"single": "threads", "bulk": "threads"}


def call(method, path, body=None, form=None):
    headers = {"Authorization": f"Bearer {KEY}"}
    data = None
    if body is not None:
        data = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    if form is not None:
        boundary = uuid.uuid4().hex
        parts = []
        for name, value in form:
            if isinstance(value, tuple):
                filename, content = value
                parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"; filename="{filename}"\r\nContent-Type: text/csv\r\n\r\n'.encode() + content + b"\r\n")
            else:
                parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"\r\n\r\n{value}\r\n'.encode())
        data = b"".join(parts) + f"--{boundary}--\r\n".encode()
        headers["Content-Type"] = f"multipart/form-data; boundary={boundary}"
    req = urllib.request.Request(BASE + path, data=data, method=method, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=90) as resp:
            return json.load(resp)
    except urllib.error.HTTPError as err:
        error = json.load(err).get("error", {})
        raise SystemExit(f"HTTP {err.code}: {error.get('code')} {error.get('message')} (request_id {error.get('request_id')})")


def main():
    if not KEY:
        sys.exit("Set NUMDETECT_API_KEY first.")
    if MODE not in DEFAULT_PRODUCTS:
        sys.exit(f"MODE must be one of: {', '.join(DEFAULT_PRODUCTS)}")
    products = os.environ.get("PRODUCTS", DEFAULT_PRODUCTS[MODE])
    if MODE == "single":
        value = os.environ.get("INPUT", "+12025550101")
        body = {"email" if "@" in value else "phone": value, "products": products.split(",")}
        if os.environ.get("COUNTRY"):
            body["country"] = os.environ["COUNTRY"]
        check = call("POST", "/checks", body)
        # results are sorted by product_id; fields is present only when status is "success"
        for result in check["results"]:
            print(result["product_id"], result["status"], json.dumps(result.get("fields")))
        return
    job_id = os.environ.get("JOB_ID")
    if not job_id:
        path = os.environ.get("FILE", "../numbers.csv")
        form = [("products", products), ("header", os.environ.get("HEADER", "true"))]
        if os.environ.get("COUNTRY"):
            form.append(("country", os.environ["COUNTRY"]))
        with open(path, "rb") as fh:
            form.append(("file", (os.path.basename(path), fh.read())))
        job_id = call("POST", "/bulk-jobs", form=form)["id"]
        print("job id:", job_id, file=sys.stderr)
    while True:
        job = call("GET", f"/bulk-jobs/{job_id}")
        print("status:", job["status"], file=sys.stderr)
        if job["status"] != "running":
            break
        time.sleep(60)  # or use the bulk_job.finished webhook
    if not job.get("result_ready"):
        sys.exit(f"Job ended with status {job['status']} and no result file.")
    output = os.environ.get("OUTPUT", "result.csv")
    with urllib.request.urlopen(job["result_url"], timeout=120) as resp, open(output, "wb") as out:
        out.write(resp.read())  # the link needs no key and works for 10 minutes
    print(f"saved {output}")
    for task in job.get("tasks", []):
        print(task["product_id"], task["country"], task["status"], json.dumps(task.get("true_counts")))


if __name__ == "__main__":
    main()
