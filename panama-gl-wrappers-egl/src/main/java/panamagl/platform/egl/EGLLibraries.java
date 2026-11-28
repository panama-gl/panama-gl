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
package panamagl.platform.egl;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import panamagl.platform.Settings;
import panamagl.platform.natives.NativeBundle;
import panamagl.platform.natives.OpenGLImplementation;
import panamagl.platform.windows.NativeLibLoader_windows;
import panamagl.platform.windows.NativeLibLoader_windows.OpenGL;

/**
 * The native libraries of an {@link EGLContext} : the EGL library, and the OpenGL library whose
 * functions the GL bindings call, on each OS.
 *
 * <table>
 * <caption>EGL and OpenGL libraries</caption>
 * <tr><th>OS</th><th>EGL</th><th>OpenGL</th><th>When missing</th></tr>
 * <tr><td>Linux</td><td><code>libEGL.so.1</code> of the system (GLVND)</td><td><code>libGL.so.1</code>
 * of the system</td><td>exception : install <code>libegl1</code> and the Mesa drivers</td></tr>
 * <tr><td>macOS</td><td><code>libEGL.dylib</code> of Mesa, installed by Homebrew</td><td>
 * <code>libGL.dylib</code> of Mesa</td><td>exception : <code>brew install mesa mesa-glu</code></td></tr>
 * <tr><td>Windows</td><td><code>libEGL.dll</code> of the native bundle of Mesa in
 * <code>panama-gl-bindings-windows-mesa</code></td><td><code>libEGL.dll</code> itself : it
 * contains its own copy of Mesa and resolves every OpenGL function ({@link GL_windows_egl}). The
 * <code>opengl32.dll</code> of the bundle is loaded too, by <code>NativeLibLoader_windows</code>, so
 * that the process uses Mesa only</td><td>exception : add the jar</td></tr>
 * </table>
 *
 * <p>On Windows, the Mesa driver is the one selected by <code>-Dpanamagl.windows.opengl</code> (or
 * <code>PANAMAGL_WINDOWS_OPENGL</code>), as for WGL : <code>mesa-llvmpipe</code>,
 * <code>mesa-d3d12</code>, <code>mesa-zink</code>, <code>mesa-zink-lavapipe</code>. The
 * <code>opengl32.dll</code> of Windows has no EGL : if none is selected, {@value #WINDOWS_DEFAULT} is
 * used, with an information message.
 *
 * <p>System properties, all optional, checked by {@link Settings} (a file given explicitly but
 * missing is an error) :
 *
 * <ul>
 * <li><code>panamagl.mesa.egl</code> : the EGL library, on every OS</li>
 * <li><code>panamagl.mesa.gl</code> : the OpenGL library of Mesa on macOS, default
 * <code>/opt/homebrew/opt/mesa/lib/libGL.dylib</code> (<code>/usr/local</code> on Intel)</li>
 * <li><code>panamagl.mesa.glu</code> : GLU of Mesa on macOS, optional</li>
 * <li><code>panamagl.mesa.vulkan</code> : the Vulkan loader on macOS, optional, preloaded for Zink,
 * which opens <code>@rpath/libvulkan.1.dylib</code></li>
 * </ul>
 *
 * <p>A process can only use one OpenGL implementation (see {@link OpenGLImplementation}) : on Linux
 * EGL shares the libGL of GLX, on macOS Mesa excludes the OpenGL of Apple (CGL), on Windows the
 * opengl32.dll of Mesa excludes the one of Windows.
 *
 * <p><img src="doc-files/native-dependencies.svg" alt="Native dependencies" style="max-width:100%"/>
 *
 * <p><img src="doc-files/backends-per-platform.svg" alt="Backends on each OS" style="max-width:100%"/>
 */
public final class EGLLibraries {
  public static final String EGL_PROPERTY = "panamagl.mesa.egl";
  public static final String GL_PROPERTY = "panamagl.mesa.gl";
  public static final String GLU_PROPERTY = "panamagl.mesa.glu";
  public static final String VULKAN_PROPERTY = "panamagl.mesa.vulkan";

  /** Installs Mesa on macOS. */
  public static final String INSTALL_MACOS = "install Mesa with 'brew install mesa mesa-glu'";

  /** Installs EGL on Linux. */
  public static final String INSTALL_LINUX =
      "install the EGL library of the system, e.g. 'apt install libegl1 libgl1-mesa-dri'";

  /** Provides EGL on Windows. */
  public static final String INSTALL_WINDOWS =
      "add org.jzy3d:panama-gl-bindings-windows-mesa to the classpath";

  /** The Mesa driver of EGL on Windows when none is selected. */
  public static final String WINDOWS_DEFAULT = "mesa-d3d12";

  /** The OS of the JVM, as far as EGL is concerned. */
  public enum OS {
    LINUX, MACOS, WINDOWS;

    public static OS current() {
      String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
      return os.startsWith("windows") ? WINDOWS
          : os.startsWith("mac") || os.startsWith("darwin") ? MACOS : LINUX;
    }
  }

  /** The Homebrew prefix : /opt/homebrew on Apple Silicon, /usr/local on Intel. */
  static String homebrew() {
    return Files.exists(Path.of("/opt/homebrew/opt/mesa")) || !Files.exists(Path.of("/usr/local/opt/mesa"))
        ? "/opt/homebrew" : "/usr/local";
  }

  private static volatile String egl;
  private static volatile OpenGL windowsOpenGL;

  private EGLLibraries() {}

  /** @return true when running on macOS. */
  public static boolean isMacOS() {
    return OS.current() == OS.MACOS;
  }

  /**
   * @return the EGL library to open, after loading the OpenGL library : a library name on Linux, an
   *         absolute path on macOS and Windows.
   */
  public static String egl() {
    load();
    return egl;
  }

  /** @return the Mesa driver used on Windows, null on other OS or before {@link #load()}. */
  public static OpenGL getWindowsOpenGL() {
    return windowsOpenGL;
  }

  /**
   * Load the OpenGL library used with EGL, once, and find the EGL library.
   *
   * @throws IllegalStateException if a library is missing, telling how to install it, or if another
   *         OpenGL implementation is already used in this process.
   */
  public static synchronized void load() {
    if (egl != null)
      return;
    switch (OS.current()) {
      case LINUX -> loadLinux();
      case MACOS -> loadMacOS();
      case WINDOWS -> loadWindows();
    }
  }

  /** @return the file given by the property, which must exist if set ; empty if not set. */
  static java.util.Optional<String> explicitFile(String property, String install) {
    String value = System.getProperty(property);
    if (value == null || value.isBlank())
      return java.util.Optional.empty();
    return Settings.file(property, null, true, install).map(Path::toString);
  }

  static void loadLinux() {
    OpenGLImplementation.claim(OpenGLImplementation.SYSTEM_LIBGL, "libGL of the system");
    opengl.linux.NativeLibLoader.load();
    egl = explicitFile(EGL_PROPERTY, INSTALL_LINUX).orElse("libEGL.so.1");
  }

  static void loadMacOS() {
    String mesa = homebrew() + "/opt/mesa/lib/";
    Path gl = Settings.file(GL_PROPERTY, Path.of(mesa + "libGL.dylib"), true, INSTALL_MACOS).get();
    Path eglPath = Settings.file(EGL_PROPERTY, Path.of(mesa + "libEGL.dylib"), true, INSTALL_MACOS).get();

    // A JVM can only use one OpenGL implementation : not Mesa's and Apple's (CGL) together
    OpenGLImplementation.claim(OpenGLImplementation.MESA_HOMEBREW, gl.toString());
    System.load(gl.toString());

    // Optional : GLU for the GLU functions of GL, the Vulkan loader for Zink
    Settings.file(GLU_PROPERTY, Path.of(homebrew() + "/opt/mesa-glu/lib/libGLU.dylib"), false,
        INSTALL_MACOS).ifPresent(p -> System.load(p.toString()));
    Settings.file(VULKAN_PROPERTY, Path.of(homebrew() + "/opt/vulkan-loader/lib/libvulkan.1.dylib"),
        false, "install it with 'brew install vulkan-loader'").ifPresent(p -> System.load(p.toString()));

    egl = eglPath.toString();
  }

  static void loadWindows() {
    OpenGL gl = NativeLibLoader_windows.selectedOpenGL();
    if (!gl.isMesa()) {
      gl = OpenGL.parse(WINDOWS_DEFAULT);
      Settings.LOGGER.log(System.Logger.Level.INFO, "PanamaGL : EGL on Windows needs Mesa, "
          + NativeLibLoader_windows.OPENGL_PROPERTY + " is not set to a Mesa driver : using " + gl.value());
    }
    NativeBundle bundle;
    try {
      bundle = NativeLibLoader_windows.bundle(gl);
    } catch (RuntimeException e) {
      throw new IllegalStateException("EGL on Windows needs the EGL library of Mesa : " + INSTALL_WINDOWS, e);
    }
    // Load the bundle as for WGL : it claims Mesa for the process (the opengl32.dll of Windows can
    // no longer be loaded), sets the driver (GALLIUM_DRIVER) and the Vulkan driver for Zink.
    // libEGL.dll does not import opengl32.dll : it contains its own copy of Mesa (GL_windows_egl)
    NativeLibLoader_windows.load(gl);

    String library = bundle.getProperty("egl.library");
    if (library == null)
      throw new IllegalStateException("The native bundle " + bundle + " has no EGL library : update "
          + "panama-gl-bindings-windows-mesa to a version providing libEGL.dll");
    egl = explicitFile(EGL_PROPERTY, INSTALL_WINDOWS)
        .orElse(bundle.extract().resolve(library).toString());
    windowsOpenGL = gl;
  }
}
