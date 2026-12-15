/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.runtime;

import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;

/**
 * Isolated classloader for a single compiled tweak version.
 */
public class TweakClassLoader extends URLClassLoader {

    public TweakClassLoader(Path classesDir, ClassLoader parent) throws MalformedURLException {
        super(new URL[]{classesDir.toUri().toURL()}, parent);
    }
}
