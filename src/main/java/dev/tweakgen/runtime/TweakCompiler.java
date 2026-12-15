/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.runtime;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Compiles Java source files in-process using {@link JavaCompiler}.
 */
public class TweakCompiler {

    private final List<String> extraClasspath;
    private final String javacPath;

    public TweakCompiler(List<String> extraClasspath) {
        this(extraClasspath, "");
    }

    public TweakCompiler(List<String> extraClasspath, String javacPath) {
        this.extraClasspath = extraClasspath == null ? List.of() : List.copyOf(extraClasspath);
        this.javacPath = javacPath == null ? "" : javacPath.trim();
    }

    public CompileResult compile(Map<String, String> files, Path sourceDir, Path classesDir) throws IOException {
        if (files == null || files.isEmpty()) {
            return new CompileResult(false, List.of("No source files provided"), List.of(), classesDir);
        }

        Files.createDirectories(sourceDir);
        Files.createDirectories(classesDir);

        List<Path> writtenFiles = new ArrayList<>();
        for (Map.Entry<String, String> entry : files.entrySet()) {
            String relPath = entry.getKey();
            if (relPath == null || relPath.isBlank() || !relPath.endsWith(".java")) {
                return new CompileResult(false, List.of("Invalid Java filename: " + relPath), List.of(), classesDir);
            }
            Path resolved = sourceDir.resolve(relPath).normalize();
            if (!resolved.startsWith(sourceDir.normalize())) {
                return new CompileResult(false, List.of("Path traversal rejected: " + relPath), List.of(), classesDir);
            }
            Files.createDirectories(resolved.getParent());
            Files.writeString(resolved, entry.getValue(), StandardCharsets.UTF_8);
            writtenFiles.add(resolved);
        }

        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            if (!javacPath.isEmpty()) {
                return compileWithExternalJavac(writtenFiles, classesDir);
            }
            return new CompileResult(false,
                    List.of("No system JavaCompiler available. Run the server on a JDK or set compiler.javac-path in config.yml."),
                    List.of(), classesDir);
        }

        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        try (StandardJavaFileManager fileManager = compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            Iterable<? extends JavaFileObject> compilationUnits = fileManager.getJavaFileObjectsFromPaths(writtenFiles);
            List<String> options = List.of(
                    "-classpath", buildClasspath(),
                    "-d", classesDir.toAbsolutePath().toString(),
                    "-proc:none",
                    "--release", "21"
            );

            JavaCompiler.CompilationTask task = compiler.getTask(null, fileManager, diagnostics, options, null, compilationUnits);
            boolean ok = Boolean.TRUE.equals(task.call());

            for (Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics()) {
                String sourceName = d.getSource() != null ? d.getSource().getName() : "<unknown>";
                String msg = String.format("%s:%d:%d: %s", sourceName, d.getLineNumber(), d.getColumnNumber(), d.getMessage(Locale.ROOT));
                if (d.getKind() == Diagnostic.Kind.ERROR) {
                    errors.add(msg);
                } else if (d.getKind() == Diagnostic.Kind.WARNING || d.getKind() == Diagnostic.Kind.MANDATORY_WARNING) {
                    warnings.add(msg);
                }
            }

            if (!ok && errors.isEmpty()) {
                errors.add("Compilation failed with unknown error.");
            }
            return new CompileResult(ok, errors, warnings, classesDir);
        }
    }

    private String buildClasspath() {
        Set<String> entries = new LinkedHashSet<>();

        // Collect URLs from classloader hierarchy (Paper PluginClassLoader, Paper server, etc.)
        ClassLoader cl = TweakCompiler.class.getClassLoader();
        while (cl != null) {
            if (cl instanceof URLClassLoader ucl) {
                for (URL url : ucl.getURLs()) {
                    try {
                        entries.add(Path.of(url.toURI()).toAbsolutePath().toString());
                    } catch (URISyntaxException | IllegalArgumentException ignored) {
                    }
                }
            }
            cl = cl.getParent();
        }

        String sysCp = System.getProperty("java.class.path");
        if (sysCp != null && !sysCp.isBlank()) {
            for (String part : sysCp.split(File.pathSeparator)) {
                if (!part.isBlank()) {
                    entries.add(part);
                }
            }
        }

        for (String extra : extraClasspath) {
            if (extra != null && !extra.isBlank()) {
                entries.add(extra);
            }
        }

        return String.join(File.pathSeparator, entries);
    }

    private CompileResult compileWithExternalJavac(List<Path> writtenFiles, Path classesDir) throws IOException {
        List<String> cmd = new ArrayList<>();
        cmd.add(javacPath);
        cmd.add("-classpath");
        cmd.add(buildClasspath());
        cmd.add("-d");
        cmd.add(classesDir.toAbsolutePath().toString());
        cmd.add("-proc:none");
        cmd.add("--release");
        cmd.add("21");
        for (Path p : writtenFiles) {
            cmd.add(p.toAbsolutePath().toString());
        }
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
        Process proc = pb.start();
        String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        try {
            int exit = proc.waitFor();
            if (exit == 0) {
                return new CompileResult(true, List.of(), List.of(), classesDir);
            }
            List<String> errors = output.isBlank()
                    ? List.of("External javac exited with code " + exit)
                    : List.of(output.split("\\R"));
            return new CompileResult(false, errors, List.of(), classesDir);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new CompileResult(false, List.of("Compilation interrupted"), List.of(), classesDir);
        }
    }
}
