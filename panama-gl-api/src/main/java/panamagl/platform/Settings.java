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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The settings of PanamaGL : a system property, or else an environment variable, always read and
 * checked the same way.
 *
 * <ul>
 * <li>{@link #choice} : an unknown value throws an {@link IllegalArgumentException} naming the
 * setting and listing the valid values, instead of being ignored ;</li>
 * <li>{@link #file} : a file given explicitly but missing is reported, as an exception if the file
 * is required, as a warning otherwise, with the way to install it ;</li>
 * <li>{@link #warn} : warnings go to the <code>System.Logger</code> named "panamagl" (by default
 * java.util.logging, on the console), e.g. when a native setting such as
 * <code>GALLIUM_DRIVER</code> did not take effect.</li>
 * </ul>
 *
 * The settings of PanamaGL :
 *
 * <table>
 * <caption>Settings</caption>
 * <tr><th>System property</th><th>Environment variable</th><th>Values</th></tr>
 * <tr><td><code>panamagl.factory</code></td><td><code>PANAMAGL_FACTORY</code></td>
 * <td>the factory : <code>linux</code>, <code>macos</code>, <code>windows</code> (default : the one of
 * the OS), <code>egl</code></td></tr>
 * <tr><td><code>panamagl.windows.opengl</code></td><td><code>PANAMAGL_WINDOWS_OPENGL</code></td>
 * <td><code>system</code> (default), <code>mesa-llvmpipe</code>, <code>mesa-d3d12</code>,
 * <code>mesa-zink</code>, <code>mesa-zink-lavapipe</code></td></tr>
 * <tr><td><code>panamagl.natives.dir</code></td><td></td><td>where native bundles are extracted</td></tr>
 * <tr><td><code>panamagl.mesa.egl</code>, <code>.gl</code>, <code>.glu</code>, <code>.vulkan</code></td><td></td>
 * <td>the libraries of Mesa on macOS</td></tr>
 * </table>
 */
public final class Settings {
  /** The logger of the warnings. */
  public static final System.Logger LOGGER = System.getLogger("panamagl");

  /**
   * Reads an environment variable : the value set by {@link NativeEnvironment#set(String, String)}
   * in this JVM if any, else {@link System#getenv(String)}. Replaceable by tests.
   */
  static Function<String, String> environment =
      name -> NativeEnvironment.getSet(name).orElseGet(() -> System.getenv(name));

  /** Receives the warnings : the logger, replaceable by tests. */
  static Consumer<String> warnings = message -> LOGGER.log(System.Logger.Level.WARNING, message);

  private Settings() {}

  /** A value and where it comes from, e.g. "-Dpanamagl.factory" or "PANAMAGL_FACTORY". */
  public record Value(String value, String source) {
  }

  /**
   * @return the system property if set, else the environment variable if set, trimmed. A blank
   *         value counts as unset.
   */
  public static Optional<Value> get(String property, String variable) {
    if (property != null) {
      String v = System.getProperty(property);
      if (v != null && !v.isBlank())
        return Optional.of(new Value(v.trim(), "-D" + property));
    }
    if (variable != null) {
      String v = environment.apply(variable);
      if (v != null && !v.isBlank())
        return Optional.of(new Value(v.trim(), variable));
    }
    return Optional.empty();
  }

  /** @return an environment variable, empty if unset or blank. */
  public static Optional<String> env(String variable) {
    String v = environment.apply(variable);
    return v == null || v.isBlank() ? Optional.empty() : Optional.of(v.trim());
  }

  /**
   * @param choices the valid values, in lower case, and what they select.
   * @return what the value of the setting selects, the default value if unset.
   * @throws IllegalArgumentException for a value that is not a choice, listing the choices.
   */
  public static <T> T choice(String property, String variable, T defaultValue, Map<String, T> choices) {
    Optional<Value> value = get(property, variable);
    if (value.isEmpty())
      return defaultValue;
    T chosen = choices.get(value.get().value().toLowerCase(Locale.ROOT));
    if (chosen == null)
      throw new IllegalArgumentException("Unknown value '" + value.get().value() + "' for "
          + value.get().source() + " : use one of " + choices.keySet().stream().sorted().toList());
    return chosen;
  }

  /**
   * A file given by a system property, or a default path.
   *
   * @param required whether a missing file must throw ; otherwise it is reported as a warning if
   *        given explicitly by the property, and silently absent if it is the default one.
   * @param install how to install the file, for the messages.
   * @return the file, empty if missing and not required.
   * @throws IllegalStateException if required and missing.
   */
  public static Optional<Path> file(String property, Path defaultPath, boolean required, String install) {
    String explicit = property == null ? null : System.getProperty(property);
    boolean isExplicit = explicit != null && !explicit.isBlank();
    Path path = isExplicit ? Path.of(explicit.trim()) : defaultPath;
    if (path != null && Files.exists(path))
      return Optional.of(path);

    String message = (isExplicit ? "-D" + property + "=" + explicit : (path == null ? property : path.toString()))
        + " not found" + (install == null ? "" : " : " + install);
    if (required)
      throw new IllegalStateException(message);
    if (isExplicit)
      warn(message);
    return Optional.empty();
  }

  /** Report a problem that does not prevent PanamaGL from running, but may surprise. */
  public static void warn(String message) {
    warnings.accept("PanamaGL : " + message);
  }
}
