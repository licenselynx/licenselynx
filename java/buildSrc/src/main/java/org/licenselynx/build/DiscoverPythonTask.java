/*
 * SPDX-FileCopyrightText: Copyright 2025 Siemens AG
 * SPDX-License-Identifier: BSD-3-Clause
 */
package org.licenselynx.build;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.inject.Inject;

import groovy.json.JsonOutput;
import groovy.json.JsonSlurper;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.file.RegularFile;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;


/**
 * Discovers a compatible Python command using {@code -V} and records the command tokens and version as JSON.
 */
@DisableCachingByDefault(because = "Discovers Python in the current environment on every invocation.")
public class DiscoverPythonTask
    extends DefaultTask
{
    public static final String MINIMUM_PYTHON_VERSION = "3.10";

    private static final List<List<String>> CANDIDATES = List.of(
        List.of("python3"), List.of("python"), List.of("py", "-3"));

    private static final Pattern VERSION_OUTPUT = Pattern.compile(
        "(?m)^Python\\s+((\\d+(?:\\.\\d+)+)(?:(?:a|b|rc)\\d+)?\\+?)(?=\\s|$)");

    private final RegularFileProperty pythonCommandFile;



    @Inject
    public DiscoverPythonTask(@Nonnull final Project pProject)
    {
        pythonCommandFile = pProject.getObjects().fileProperty();
        pythonCommandFile.set(new File(getTemporaryDir(), "python.json"));
        setDescription("Discover an available Python " + MINIMUM_PYTHON_VERSION + "+ interpreter.");
        getOutputs().upToDateWhen(task -> false);
    }



    @TaskAction
    public void execute()
    {
        List<String> command = List.of();
        String version = null;
        for (final List<String> candidate : CANDIDATES) {
            version = discoverVersion(candidate);
            if (version != null) {
                command = candidate;
                break;
            }
        }

        final Map<String, Object> result = new LinkedHashMap<>();
        result.put("command", command);
        result.put("version", version);

        final File outputFile = pythonCommandFile.get().getAsFile();
        try {
            Files.createDirectories(outputFile.toPath().getParent());
            Files.writeString(outputFile.toPath(), JsonOutput.toJson(result), StandardCharsets.UTF_8);
        }
        catch (IOException e) {
            throw new GradleException("Failed to write Python discovery result to " + outputFile, e);
        }

        if (command.isEmpty()) {
            getLogger().error("Python {}+ not found.", MINIMUM_PYTHON_VERSION);
        }
        else {
            getLogger().lifecycle("Using Python {}: {}", version, String.join(" ", command));
        }
    }



    @Nullable
    private String discoverVersion(@Nonnull final List<String> pCommand)
    {
        final File probeOutput = new File(getTemporaryDir(), "python-version.txt");
        Process process = null;
        try {
            List<String> probe = new ArrayList<>(pCommand);
            probe.add("-V");
            process = new ProcessBuilder(probe)
                .redirectErrorStream(true)
                .redirectOutput(probeOutput)
                .start();

            final long waitInterval = 5L;
            if (process.waitFor(waitInterval, TimeUnit.SECONDS) && process.exitValue() == 0) {
                Matcher version = VERSION_OUTPUT.matcher(
                    Files.readString(probeOutput.toPath(), StandardCharsets.UTF_8));
                if (version.find() && isSupportedVersion(version.group(2))) {
                    return version.group(1);
                }
            }
        }
        catch (IOException | NumberFormatException e) {
            // Try the next candidate.
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GradleException("Interrupted while discovering Python.", e);
        }
        finally {
            if (process != null) {
                process.destroyForcibly();
            }
        }
        return null;
    }



    private static boolean isSupportedVersion(@Nonnull final String pVersion)
    {
        String[] actual = pVersion.split("\\.");
        String[] required = MINIMUM_PYTHON_VERSION.split("\\.");
        for (int i = 0; i < Math.max(actual.length, required.length); ++i) {
            int actualPart = i < actual.length ? Integer.parseInt(actual[i]) : 0;
            int requiredPart = i < required.length ? Integer.parseInt(required[i]) : 0;
            if (actualPart != requiredPart) {
                return actualPart > requiredPart;
            }
        }
        return true;
    }



    @Nonnull
    @OutputFile
    public RegularFileProperty getPythonCommandFile()
    {
        return pythonCommandFile;
    }



    /**
     * Reads the command from the task output, or an empty list when no supported Python was found.
     *
     * @return a Provider for the Python command that will work in this environment
     */
    @Nonnull
    @Internal
    public Provider<List<String>> getPythonCommand()
    {
        return pythonCommandFile.map(DiscoverPythonTask::readPythonCommand);
    }



    @SuppressWarnings("unchecked")
    private static List<String> readPythonCommand(@Nonnull final RegularFile pFile)
    {
        Map<?, ?> result = (Map<?, ?>) new JsonSlurper().parse(pFile.getAsFile(), StandardCharsets.UTF_8.name());
        return List.copyOf((List<String>) result.get("command"));
    }
}
