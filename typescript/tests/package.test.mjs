/**
 * SPDX-FileCopyrightText: Copyright 2025 Siemens AG
 * SPDX-License-Identifier: BSD-3-Clause
 */
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import fs from 'node:fs/promises';
import { createRequire } from 'node:module';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';

const root = process.cwd();

test('packed package resolves every source mapping', async () => {
    const directory = await fs.mkdtemp(path.join(os.tmpdir(), 'licenselynx-package-'));

    try {
        const filename = execFileSync('npm', ['pack', '--quiet', '--pack-destination', directory], {
            cwd: root,
            encoding: 'utf8',
        }).trim();
        const tarball = path.join(directory, filename);
        const packageJson = path.join(directory, 'package.json');

        assert.ok(await fs.stat(path.join(root, 'dist', 'index.js')));
        assert.ok(await fs.stat(path.join(root, 'dist', 'index.d.ts')));
        assert.ok(await fs.stat(path.join(root, 'dist', 'resources', 'merged_data.json')));
        await fs.writeFile(packageJson, JSON.stringify({ private: true }));
        execFileSync('npm', ['install', '--ignore-scripts', '--no-package-lock', tarball], {
            cwd: directory,
            stdio: 'inherit',
        });

        const casesPath = path.join(directory, 'lookup_cases.json');
        execFileSync('python3', ['../scripts/src/load/merge_data.py', '--lookup-cases', casesPath], { cwd: root });
        const cases = JSON.parse(await fs.readFile(casesPath, 'utf8'));
        assert.ok(Object.keys(cases.stableMap).length > 0);

        const { map } = createRequire(packageJson)('@licenselynx/licenselynx');
        for (const [scope, entries] of Object.entries(cases)) {
            const risky = scope === 'riskyMap';
            const org = scope === 'stableMap' || risky ? undefined : scope;
            for (const [alias, { id, src }] of Object.entries(entries)) {
                assert.deepEqual(map(alias, risky, org), { id, src }, `${scope}: ${alias}`);
            }
        }

        const result = map('0BSD');

        assert.equal(result.id, '0BSD');
        assert.deepEqual(map('eXpAt'), { id: 'MIT', src: 'spdx' });
        assert.throws(() => map('MİT'));
        assert.deepEqual(map('LICENCE LIBRE DU QUÉBEC – PERMISSIVE VERSION 1.1'), { id: 'LiLiQ-P-1.1', src: 'spdx' });
    } finally {
        await fs.rm(directory, { recursive: true, force: true });
    }
});
