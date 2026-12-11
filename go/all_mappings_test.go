//go:build integration

// SPDX-FileCopyrightText: Copyright 2026 Siemens AG
// SPDX-License-Identifier: BSD-3-Clause

package licenselynx_test

import (
	"encoding/json"
	"os"
	"path/filepath"
	"testing"

	licenselynx "github.com/licenselynx/licenselynx/v2/go"
)

func TestAllSourceMappings(t *testing.T) {
	t.Parallel()

	content, err := os.ReadFile(filepath.Join("..", "_support", "lookup_cases.json"))
	if err != nil {
		t.Fatal(err)
	}
	var cases map[string]map[string]licenselynx.LicenseObject
	if err := json.Unmarshal(content, &cases); err != nil {
		t.Fatal(err)
	}
	if len(cases["stableMap"]) == 0 {
		t.Fatal("expected stable lookup cases")
	}

	for scope, entries := range cases {
		var opts []licenselynx.Option
		if scope == "riskyMap" {
			opts = append(opts, licenselynx.WithRisky())
		} else if scope != "stableMap" {
			opts = append(opts, licenselynx.WithOrganization(licenselynx.Organization(scope)))
		}
		for alias, want := range entries {
			result, ok := licenselynx.Map(alias, opts...)
			if !ok || result != want {
				t.Fatalf("%s: %q resolved to %+v (found: %t), want %+v", scope, alias, result, ok, want)
			}
		}
	}
}
