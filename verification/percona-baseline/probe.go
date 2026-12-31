package main

import (
	"bufio"
	"encoding/json"
	"fmt"
	"github.com/percona/go-mysql/query"
	"os"
)

type Case struct {
	Name        string `json:"name"`
	SQL         string `json:"sql"`
	Replace     bool   `json:"replaceNumbersInWords"`
	Fingerprint string `json:"fingerprint"`
	ID          string `json:"id"`
}

func main() {
	scan := bufio.NewScanner(os.Stdin)
	scan.Buffer(make([]byte, 8192), 16<<20)
	enc := json.NewEncoder(os.Stdout)
	enc.SetEscapeHTML(false)
	for scan.Scan() {
		var c Case
		if err := json.Unmarshal(scan.Bytes(), &c); err != nil {
			panic(err)
		}
		query.ReplaceNumbersInWords = c.Replace
		c.Fingerprint = query.Fingerprint(c.SQL)
		c.ID = query.Id(c.Fingerprint)
		if err := enc.Encode(c); err != nil {
			panic(err)
		}
	}
	if err := scan.Err(); err != nil {
		panic(err)
	}
	fmt.Fprintln(os.Stderr, "Probe complete")
}
