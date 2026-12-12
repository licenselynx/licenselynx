/*
 * SPDX-FileCopyrightText: Copyright 2025 Siemens AG
 * SPDX-License-Identifier: BSD-3-Clause
 */
package org.licenselynx;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;


/**
 * Checks original spellings through the packaged library's public API.
 */
public class AllMappingsTest
{
    private static final String FIXTURE_FILENAME = "lookup_cases.json";



    @Test
    public void mapsEverySourceEntry()
        throws IOException
    {
        Assertions.assertTrue(LicenseLynx.class.getProtectionDomain().getCodeSource().getLocation()
            .getPath().endsWith(".jar"), "Expected the built JAR, not project classes");
        JsonObject cases = loadFixture();
        Assertions.assertFalse(cases.getAsJsonObject("stableMap").isEmpty());

        for (Map.Entry<String, JsonElement> scope : cases.entrySet()) {
            boolean risky = "riskyMap".equals(scope.getKey());
            Organization org = "stableMap".equals(scope.getKey()) || risky
                ? null : Organization.fromValue(scope.getKey());
            for (Map.Entry<String, JsonElement> entry : scope.getValue().getAsJsonObject().entrySet()) {
                String alias = entry.getKey();
                String message = scope.getKey() + ": " + alias;
                JsonObject expected = entry.getValue().getAsJsonObject();
                LicenseObject result = LicenseLynx.map(alias, risky, org);
                Assertions.assertNotNull(result, message);
                Assertions.assertEquals(expected.get("id").getAsString(), result.getId(), message);
                Assertions.assertEquals(expected.get("src").getAsString(),
                    result.getCanonicalSource().getValue(), message);
            }
        }
    }



    private static JsonObject loadFixture()
        throws IOException
    {
        InputStream fixture = AllMappingsTest.class.getResourceAsStream("/" + FIXTURE_FILENAME);
        Assertions.assertNotNull(fixture, "Expected " + FIXTURE_FILENAME + " on the integration test classpath");
        try (InputStreamReader reader = new InputStreamReader(fixture, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
