/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.security;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Inspects compiled {@code .class} constant pools before loading to block dangerous APIs
 * such as {@code Runtime.exec}, {@code ProcessBuilder}, {@code System.exit}, reflection abuse,
 * and unauthorized networking.
 */
public class TweakSecurityScanner {

    private final SecurityPolicy policy;

    public TweakSecurityScanner(SecurityPolicy policy) {
        this.policy = policy == null ? SecurityPolicy.defaultStrict() : policy;
    }

    public List<String> scanDirectory(Path classesDir) throws IOException {
        if (!policy.enabled() || classesDir == null || !Files.isDirectory(classesDir)) {
            return List.of();
        }
        Set<String> violations = new LinkedHashSet<>();
        try (Stream<Path> walk = Files.walk(classesDir)) {
            for (Path p : walk.filter(f -> Files.isRegularFile(f) && f.toString().endsWith(".class")).toList()) {
                String rel = classesDir.relativize(p).toString().replace('\\', '/');
                byte[] bytes = Files.readAllBytes(p);
                scanClassBytes(rel, bytes, violations);
            }
        }
        return new ArrayList<>(violations);
    }

    private void scanClassBytes(String classFile, byte[] bytes, Set<String> violations) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int magic = in.readInt();
            if (magic != 0xCAFEBABE) {
                violations.add(classFile + ": invalid class magic");
                return;
            }
            in.readUnsignedShort(); // minor
            in.readUnsignedShort(); // major
            int cpCount = in.readUnsignedShort();

            String[] utf8 = new String[cpCount];
            int[] classNameIndex = new int[cpCount];
            int[] natNameIndex = new int[cpCount];
            int[] natDescIndex = new int[cpCount];
            List<int[]> memberRefs = new ArrayList<>(); // [tag, classIndex, natIndex]

            for (int i = 1; i < cpCount; i++) {
                int tag = in.readUnsignedByte();
                switch (tag) {
                    case 1 -> { // CONSTANT_Utf8
                        int len = in.readUnsignedShort();
                        byte[] data = in.readNBytes(len);
                        utf8[i] = new String(data, StandardCharsets.UTF_8);
                    }
                    case 3, 4 -> in.readInt(); // Integer, Float
                    case 5, 6 -> { // Long, Double (takes 2 slots)
                        in.readLong();
                        i++;
                    }
                    case 7 -> classNameIndex[i] = in.readUnsignedShort(); // Class
                    case 8, 16, 19, 20 -> in.readUnsignedShort(); // String, MethodType, Module, Package
                    case 9, 10, 11 -> { // Fieldref, Methodref, InterfaceMethodref
                        int clsIdx = in.readUnsignedShort();
                        int natIdx = in.readUnsignedShort();
                        memberRefs.add(new int[]{tag, clsIdx, natIdx});
                    }
                    case 12 -> { // NameAndType
                        natNameIndex[i] = in.readUnsignedShort();
                        natDescIndex[i] = in.readUnsignedShort();
                    }
                    case 15 -> { // MethodHandle
                        in.readUnsignedByte();
                        in.readUnsignedShort();
                    }
                    case 17, 18 -> { // Dynamic, InvokeDynamic
                        in.readUnsignedShort();
                        in.readUnsignedShort();
                    }
                    default -> throw new IOException("Unknown constant pool tag " + tag + " in " + classFile);
                }
            }

            // Check referenced classes
            for (int i = 1; i < cpCount; i++) {
                if (classNameIndex[i] > 0) {
                    String internalName = utf8[classNameIndex[i]];
                    if (internalName != null) {
                        checkClassReference(classFile, internalName, violations);
                    }
                }
            }

            // Check referenced methods/fields
            for (int[] ref : memberRefs) {
                int clsIdx = ref[1];
                int natIdx = ref[2];
                String owner = classNameIndex[clsIdx] > 0 ? utf8[classNameIndex[clsIdx]] : null;
                String member = natNameIndex[natIdx] > 0 ? utf8[natNameIndex[natIdx]] : null;
                if (owner != null && member != null) {
                    checkMemberReference(classFile, owner, member, violations);
                }
            }
        }
    }

    private void checkClassReference(String classFile, String internalName, Set<String> violations) {
        if (policy.blockProcessExec()) {
            if (internalName.equals("java/lang/ProcessBuilder")
                    || internalName.equals("java/lang/Process")
                    || internalName.equals("java/lang/Runtime")) {
                violations.add(classFile + ": blocked process/runtime class " + internalName);
            }
        }
        if (policy.blockReflection()) {
            if (internalName.startsWith("java/lang/reflect/")
                    || internalName.startsWith("java/lang/invoke/MethodHandles")
                    || internalName.equals("sun/misc/Unsafe")
                    || internalName.equals("jdk/internal/misc/Unsafe")
                    || internalName.equals("java/lang/ClassLoader")
                    || internalName.equals("java/net/URLClassLoader")
                    || internalName.startsWith("javax/script/")) {
                violations.add(classFile + ": blocked reflection/classloader API " + internalName);
            }
        }
        if (policy.blockNetwork()) {
            if (internalName.startsWith("java/net/")
                    || internalName.startsWith("java/net/http/")
                    || internalName.startsWith("javax/net/")) {
                violations.add(classFile + ": blocked network API " + internalName);
            }
        }
        if (policy.blockRawIo()) {
            if (internalName.equals("java/io/FileWriter")
                    || internalName.equals("java/io/FileOutputStream")
                    || internalName.equals("java/nio/file/Files")) {
                violations.add(classFile + ": blocked raw file I/O API " + internalName);
            }
        }
    }

    private void checkMemberReference(String classFile, String owner, String member, Set<String> violations) {
        if (policy.blockProcessExec()) {
            if (owner.equals("java/lang/System") && (member.equals("exit") || member.equals("load") || member.equals("loadLibrary"))) {
                violations.add(classFile + ": blocked call java/lang/System." + member);
            }
            if (owner.equals("java/lang/Runtime") && (member.equals("exec") || member.equals("halt") || member.equals("exit"))) {
                violations.add(classFile + ": blocked call java/lang/Runtime." + member);
            }
        }
        if (policy.blockReflection()) {
            if (owner.equals("java/lang/Class") && (member.equals("forName") || member.equals("getDeclaredMethod")
                    || member.equals("getDeclaredField") || member.equals("getMethod") || member.equals("getField"))) {
                violations.add(classFile + ": blocked reflection call java/lang/Class." + member);
            }
        }
    }
}
