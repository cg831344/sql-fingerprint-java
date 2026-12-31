// Command gen-lowercase prints the Java source of a table holding every code point
// whose unicode.ToLower value differs from itself. The Java port uses this table
// instead of Character.toLowerCase so that the result does not depend on the
// Unicode version of the JDK that runs the library.
//
// Usage (must be run with the Go version the port targets):
//
//	go run tools/gen-lowercase/main.go > src/main/java/com/github/cg831344/sqlfingerprint/internal/GoUnicodeLower.java
package main

import (
	"fmt"
	"runtime"
	"unicode"
)

func main() {
	const header = `// GENERATED FILE -- DO NOT EDIT.
//
// Produced by tools/gen-lowercase/main.go with %s (unicode.Version %s).
// Each pair is (code point, unicode.ToLower(code point)). Pairs are sorted by
// code point; lookup is a binary search.
`

	fmt.Printf(header, runtime.Version(), unicode.Version)
	fmt.Println("package com.github.cg831344.sqlfingerprint.internal;")
	fmt.Println()
	fmt.Println("final class GoUnicodeLower {")
	fmt.Println()
	fmt.Println("\tstatic final int[] LOWER = {")
	n := 0
	const perLine = 8
	fmt.Print("\t\t\t")
	for r := rune(0); r <= unicode.MaxRune; r++ {
		l := unicode.ToLower(r)
		if l == r {
			continue
		}
		fmt.Printf("0x%X, 0x%X, ", r, l)
		n++
		if n%perLine == 0 {
			fmt.Print("\n\t\t\t")
		}
	}
	fmt.Println("\n\t};")
	fmt.Printf("\n\tprivate static final int COUNT = %d;\n", n)
	fmt.Println("}")
}
