/*******************************************************************************
 * Copyright (c) 2022, 2023 Martin Pernollet & contributors.
 *
 * This library is free software; you can redistribute it and/or modify it under the terms of the
 * GNU Lesser General Public License as published by the Free Software Foundation; either version
 * 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without
 * even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License along with this library;
 * if not, write to the Free Software Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA
 * 02110-1301, USA
 *******************************************************************************/
package panamagl.platform;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The environment of the process, as native code reads it : Mesa reads <code>GALLIUM_DRIVER</code>
 * or <code>LIBGL_ALWAYS_SOFTWARE</code>, the Vulkan loader <code>VK_DRIVER_FILES</code>, with
 * <code>getenv</code>. {@link System#getenv()} is a copy, made at its first call, which Java cannot
 * change : {@link #set(String, String)} changes the environment of the process instead.
 *
 * <ul>
 * <li>Linux, macOS : <code>setenv</code> of the C library.</li>
 * <li>Windows : <code>SetEnvironmentVariableW</code> (the environment block, read by the Vulkan
 * loader and copied by a DLL with its own C runtime when loaded) and <code>_wputenv_s</code> of the
 * Universal C Runtime (read by <code>getenv</code> of the DLLs sharing it).</li>
 * </ul>
 *
 * A variable must be set before the native code reads it : e.g. before creating the first OpenGL
 * context. The values set are also returned by {@link Settings#env(String)}, so that PanamaGL
 * checks the settings in effect.
 */
public final class NativeEnvironment {
  /** The variables set by {@link #set(String, String)}. */
  static final Map<String, String> SET = new ConcurrentHashMap<>();

  private static final Linker LINKER = Linker.nativeLinker();

  private NativeEnvironment() {}

  static boolean isWindows() {
    return System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows");
  }

  /**
   * Set a variable of the environment of the process.
   *
   * @throws IllegalStateException if the OS refuses it.
   */
  public static void set(String name, String value) {
    if (name == null || name.isEmpty() || name.contains("=") || value == null)
      throw new IllegalArgumentException("Invalid environment variable " + name + "=" + value);
    try (Arena arena = Arena.ofConfined()) {
      if (isWindows()) {
        SymbolLookup kernel32 = SymbolLookup.libraryLookup("kernel32", Arena.global());
        MethodHandle set = LINKER.downcallHandle(kernel32.find("SetEnvironmentVariableW").orElseThrow(),
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
        if ((int) set.invokeExact(wide(arena, name), wide(arena, value)) == 0)
          throw new IllegalStateException("SetEnvironmentVariableW failed for " + name);
        Optional<MemorySegment> putenv = ucrt().flatMap(u -> u.find("_wputenv_s"));
        if (putenv.isPresent()) {
          MethodHandle h = LINKER.downcallHandle(putenv.get(), FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
          int ignored = (int) h.invokeExact(wide(arena, name), wide(arena, value));
        }
      } else {
        MethodHandle setenv = LINKER.downcallHandle(LINKER.defaultLookup().find("setenv").orElseThrow(),
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT));
        if ((int) setenv.invokeExact(arena.allocateFrom(name), arena.allocateFrom(value), 1) != 0)
          throw new IllegalStateException("setenv failed for " + name);
      }
    } catch (RuntimeException e) {
      throw e;
    } catch (Throwable t) {
      throw new IllegalStateException(t);
    }
    SET.put(name, value);
  }

  /**
   * @return the variable as native code reads it : <code>getenv</code> of the C library on Linux
   *         and macOS, the environment block on Windows.
   */
  public static Optional<String> get(String name) {
    try (Arena arena = Arena.ofConfined()) {
      if (isWindows()) {
        SymbolLookup kernel32 = SymbolLookup.libraryLookup("kernel32", Arena.global());
        MethodHandle get = LINKER.downcallHandle(kernel32.find("GetEnvironmentVariableW").orElseThrow(),
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT));
        int capacity = 32767;
        MemorySegment buffer = arena.allocate(capacity * 2L);
        int length = (int) get.invokeExact(wide(arena, name), buffer, capacity);
        return length <= 0 ? Optional.empty()
            : Optional.of(new String(buffer.asSlice(0, length * 2L).toArray(ValueLayout.JAVA_BYTE),
                StandardCharsets.UTF_16LE));
      }
      MethodHandle getenv = LINKER.downcallHandle(LINKER.defaultLookup().find("getenv").orElseThrow(),
          FunctionDescriptor.of(ADDRESS, ADDRESS));
      MemorySegment value = (MemorySegment) getenv.invokeExact(arena.allocateFrom(name));
      return value.address() == 0 ? Optional.empty()
          : Optional.of(value.reinterpret(32767).getString(0));
    } catch (RuntimeException e) {
      throw e;
    } catch (Throwable t) {
      throw new IllegalStateException(t);
    }
  }

  /** @return the value given to {@link #set(String, String)} in this JVM, if any. */
  public static Optional<String> getSet(String name) {
    return Optional.ofNullable(SET.get(name));
  }

  private static Optional<SymbolLookup> ucrt() {
    try {
      return Optional.of(SymbolLookup.libraryLookup("ucrtbase", Arena.global()));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  private static MemorySegment wide(Arena arena, String s) {
    return arena.allocateFrom(s, StandardCharsets.UTF_16LE);
  }
}
