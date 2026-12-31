// Read JSONL cases from stdin and recompute the fingerprint and ID for each.
// Recover per case so a Go panic does not hide the remaining results.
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
