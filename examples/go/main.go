// NumDetect API example: single, bulk.
//
//	export NUMDETECT_API_KEY=YOUR_API_KEY
//	MODE=single go run .
//
// Environment: MODE, PRODUCTS, INPUT, COUNTRY, FILE, HEADER, JOB_ID, OUTPUT, API_BASE_URL.
package main

import (
	"bytes"
	"encoding/json"
	"fmt"
	"io"
	"mime/multipart"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"time"
)

var defaultProducts = map[string]string{"single": "threads", "bulk": "threads"}

func env(name, fallback string) string {
	if v, ok := os.LookupEnv(name); ok {
		return v
	}
	return fallback
}

var (
	base   = strings.TrimRight(env("API_BASE_URL", "https://api.numdetect.com"), "/") + "/api/v1"
	key    = os.Getenv("NUMDETECT_API_KEY")
	client = &http.Client{Timeout: 90 * time.Second}
)

func call(method, path, contentType string, body io.Reader, out any) {
	req, err := http.NewRequest(method, base+path, body)
	check(err)
	req.Header.Set("Authorization", "Bearer "+key)
	if contentType != "" {
		req.Header.Set("Content-Type", contentType)
	}
	resp, err := client.Do(req)
	check(err)
	defer resp.Body.Close()
	raw, err := io.ReadAll(resp.Body)
	check(err)
	if resp.StatusCode >= 300 {
		fail(fmt.Sprintf("HTTP %d: %s", resp.StatusCode, raw))
	}
	check(json.Unmarshal(raw, out))
}

type result struct {
	ProductID string         `json:"product_id"`
	Status    string         `json:"status"`
	Fields    map[string]any `json:"fields"`
}

type task struct {
	ProductID  string         `json:"product_id"`
	Country    string         `json:"country"`
	Status     string         `json:"status"`
	TrueCounts map[string]int `json:"true_counts"`
}

type job struct {
	ID          string `json:"id"`
	Status      string `json:"status"`
	ResultReady bool   `json:"result_ready"`
	ResultURL   string `json:"result_url"`
	Tasks       []task `json:"tasks"`
}

func main() {
	if key == "" {
		fail("Set NUMDETECT_API_KEY first.")
	}
	mode := env("MODE", "single")
	products, ok := defaultProducts[mode]
	if !ok {
		fail("unsupported MODE: " + mode)
	}
	products = env("PRODUCTS", products)
	if mode == "single" {
		value := env("INPUT", "+12025550101")
		kind := "phone"
		if strings.Contains(value, "@") {
			kind = "email"
		}
		body := map[string]any{kind: value, "products": strings.Split(products, ",")}
		if c := os.Getenv("COUNTRY"); c != "" {
			body["country"] = c
		}
		raw, _ := json.Marshal(body)
		var out struct {
			Results []result `json:"results"`
		}
		call("POST", "/checks", "application/json", bytes.NewReader(raw), &out)
		// results are sorted by product_id; Fields is set only when Status is "success"
		for _, r := range out.Results {
			fields, _ := json.Marshal(r.Fields)
			fmt.Println(r.ProductID, r.Status, string(fields))
		}
		return
	}
	jobID := os.Getenv("JOB_ID")
	if jobID == "" {
		file := env("FILE", "../numbers.csv")
		content, err := os.ReadFile(file)
		check(err)
		var buf bytes.Buffer
		w := multipart.NewWriter(&buf)
		check(w.WriteField("products", products))
		check(w.WriteField("header", env("HEADER", "true")))
		if c := os.Getenv("COUNTRY"); c != "" {
			check(w.WriteField("country", c))
		}
		part, err := w.CreateFormFile("file", filepath.Base(file))
		check(err)
		_, err = part.Write(content)
		check(err)
		check(w.Close())
		var created job
		call("POST", "/bulk-jobs", w.FormDataContentType(), &buf, &created)
		jobID = created.ID
		fmt.Fprintln(os.Stderr, "job id:", jobID)
	}
	var j job
	for {
		call("GET", "/bulk-jobs/"+jobID, "", nil, &j)
		fmt.Fprintln(os.Stderr, "status:", j.Status)
		if j.Status != "running" {
			break
		}
		time.Sleep(60 * time.Second) // or use the bulk_job.finished webhook
	}
	if !j.ResultReady {
		fail("job ended with status " + j.Status + " and no result file")
	}
	resp, err := client.Get(j.ResultURL) // the link needs no key and works for 10 minutes
	check(err)
	defer resp.Body.Close()
	output := env("OUTPUT", "result.csv")
	f, err := os.Create(output)
	check(err)
	_, err = io.Copy(f, resp.Body)
	check(err)
	check(f.Close())
	fmt.Println("saved", output)
	for _, t := range j.Tasks {
		fmt.Println(t.ProductID, t.Country, t.Status, t.TrueCounts)
	}
}

func check(err error) {
	if err != nil {
		fail(err.Error())
	}
}

func fail(msg string) {
	fmt.Fprintln(os.Stderr, msg)
	os.Exit(1)
}
