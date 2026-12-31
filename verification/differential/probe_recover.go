// probe_recover.go reads JSONL cases from stdin (the same schema as
// cases.jsonl) and writes one JSON object per case to stdout.
//
// Unlike verification/percona-baseline/probe.go it recovers from a panic in
// query.Fingerprint, so one crashing input does not hide the results of the
// remaining cases. A recovered case is reported with "panic": true.
package main

import (
	"bufio"
	"encoding/json"
	"fmt"
	"os"

	"github.com/percona/go-mysql/query"
)

type Case struct {
	Name        string `json:"name"`
	SQL         string `json:"sql"`
	Replace     bool   `json:"replaceNumbersInWords"`
	Fingerprint string `json:"fingerprint"`
	ID          string `json:"id"`
	Panic       bool   `json:"panic,omitempty"`
}

func main() {
	scan := bufio.NewScanner(os.Stdin)
	scan.Buffer(make([]byte, 64*1024), 64<<20)
	enc := json.NewEncoder(os.Stdout)
	enc.SetEscapeHTML(false)
	n, panics := 0, 0
	for scan.Scan() {
		var c Case
		if err := json.Unmarshal(scan.Bytes(), &c); err != nil {
			panic(err)
		}
		query.ReplaceNumbersInWords = c.Replace
		fingerprint(&c)
		n++
		if c.Panic {
			panics++
		}
		if err := enc.Encode(c); err != nil {
			panic(err)
		}
	}
	if err := scan.Err(); err != nil {
		panic(err)
	}
	fmt.Fprintf(os.Stderr, "Probe complete: %d cases, %d panics\n", n, panics)
}

func fingerprint(c *Case) {
	defer func() {
		if recover() != nil {
			c.Panic = true
			c.Fingerprint = ""
			c.ID = ""
		}
	}()
	c.Fingerprint = query.Fingerprint(c.SQL)
	c.ID = query.Id(c.Fingerprint)
}
