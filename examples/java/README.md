# Java example

Java 11+, standard library only (`java Client.java` runs it without a build step).

```sh
export NUMDETECT_API_KEY=YOUR_API_KEY
MODE=single java Client.java
```

`MODE` is one of `single`, `bulk`. Optional environment variables: PRODUCTS, INPUT, COUNTRY, FILE, HEADER, JOB_ID, OUTPUT, API_BASE_URL.
Keep the key on a trusted server and never commit it.
