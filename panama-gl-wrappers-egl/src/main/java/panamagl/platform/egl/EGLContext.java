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

import static panamagl.platform.egl.EGL.*;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.util.Map;
import java.util.Optional;
import panamagl.Debug;
import panamagl.opengl.AGLContext;
import panamagl.opengl.GLContext;
import panamagl.platform.Settings;
import panamagl.platform.windows.NativeLibLoader_windows;
import panamagl.platform.windows.NativeLibLoader_windows.OpenGL;

/**
 * A headless OpenGL context created with EGL, without window nor display, on Linux, macOS and
 * Windows.
 *
 * <p>PanamaGL always renders into an {@link panamagl.offscreen.FBO} and reads the pixels back, so
 * the context never needs a window. EGL lets the driver loader choose the OpenGL implementation,
 * which makes it possible to run the unchanged {@link panamagl.opengl.GL} calls on OpenGL
 * implementations layered over another graphics API, such as Mesa Zink (OpenGL over Vulkan). It is
 * created by {@link PanamaGLFactory_egl}, selected by name :
 *
 * <pre>
 * -Dpanamagl.factory=egl             or the environment variable PANAMAGL_FACTORY=egl
 *
 * Linux, macOS :
 * GALLIUM_DRIVER=zink                OpenGL over Vulkan
 * LIBGL_ALWAYS_SOFTWARE=1            only to let Zink use a CPU Vulkan device such as lavapipe
 *
 * Windows :
 * -Dpanamagl.windows.opengl=mesa-llvmpipe | mesa-d3d12 | mesa-zink | mesa-zink-lavapipe
 * </pre>
 *
 * <p>The EGL and OpenGL libraries of each OS are given by {@link EGLLibraries}. After the creation
 * of the context, the renderer is compared to the driver requested (<code>GALLIUM_DRIVER</code>, or
 * the Mesa driver on Windows) : as Mesa silently falls back to another driver when the requested one
 * fails, a mismatch is reported as a warning (see {@link Settings#warn(String)}), with what may
 * explain it.
 *
 * <p>The context is created on the <code>EGL_MESA_platform_surfaceless</code> platform when
 * available, on the default EGL display otherwise, without config
 * (<code>EGL_KHR_no_config_context</code>) nor surface (<code>EGL_KHR_surfaceless_context</code>).
 * It requests a compatibility profile by default, since Jzy3D relies on immediate mode, or a core
 * profile of a given version with {@link #setCoreProfile(int, int)}.
 *
 * <p>The OpenGL functions are resolved with <code>eglGetProcAddress</code> by
 * {@link GLFunctionLoader_egl}.
 *
 * <p>How EGL plugs into the OpenGL bindings of PanamaGL : only the creation of the context and the
 * resolution of the functions change.
 *
 * <p><img src="doc-files/egl-gl-glext.svg" alt="EGL, GL and GLEXT in PanamaGL" style="max-width:100%"/>
 *
 * <p>The layers below EGL, from Mesa to the hardware, through Zink and Vulkan :
 *
 * <p><img src="doc-files/egl-zink-stack.svg" alt="EGL, Mesa, Zink and Vulkan" style="max-width:100%"/>
 *
 * <p>The backends available on each OS, and their native dependencies :
 *
 * <p><img src="doc-files/backends-per-platform.svg" alt="Backends on each OS" style="max-width:100%"/>
 *
 * <p><img src="doc-files/native-dependencies.svg" alt="Native dependencies" style="max-width:100%"/>
 */
public class EGLContext extends AGLContext implements GLContext {
  static final int GL_VENDOR = 0x1F00;
  static final int GL_RENDERER = 0x1F01;
  static final int GL_VERSION = 0x1F02;

  /** The EGL platform the display was obtained from. */
  public enum Platform {
    SURFACELESS, DEFAULT
  }

  protected boolean debug = Debug.check(GLContext.class, EGLContext.class);

  protected MemorySegment display = MemorySegment.NULL;
  protected MemorySegment context = MemorySegment.NULL;
  protected Platform platform;
  protected int[] eglVersion;

  protected String renderer;
  protected String version;

  protected boolean coreProfile = false;
  protected int coreMajor = 3;
  protected int coreMinor = 3;

  /** True once an EGL context has been created in this process. */
  protected static volatile boolean used = false;

  /** @return true once an EGL context has been created in this process. */
  public static boolean isUsed() {
    return used;
  }

  public EGLContext() {
    super();
    initArena();
    // The OpenGL library of the OS (libGL with GLVND on Linux, Mesa on macOS and Windows)
    EGLLibraries.load();
  }

  /** Request a core profile of the given version instead of the default compatibility profile. */
  public void setCoreProfile(int major, int minor) {
    this.coreProfile = true;
    this.coreMajor = major;
    this.coreMinor = minor;
  }

  public boolean isCoreProfile() {
    return coreProfile;
  }

  @Override
  public void init() {
    EGL egl = EGL.get();

    display = egl.platformDisplay(EGL_PLATFORM_SURFACELESS_MESA);
    platform = Platform.SURFACELESS;
    eglVersion = display.address() == 0 ? null : egl.initialize(display);

    if (eglVersion == null) {
      display = egl.defaultDisplay();
      platform = Platform.DEFAULT;
      if (display.address() == 0)
        throw new IllegalStateException("EGL : no display");
      eglVersion = egl.initialize(display);
      if (eglVersion == null)
        throw new IllegalStateException("EGL : eglInitialize failed, error 0x"
            + Integer.toHexString(egl.error()) + driverHints(requestedDriver(),
                Settings.env("LIBGL_ALWAYS_SOFTWARE").isPresent(), vulkanDrivers()));
    }

    if (!egl.bindAPI(EGL_OPENGL_API))
      throw new IllegalStateException("EGL : desktop OpenGL API not available");

    int[] attributes = coreProfile
        ? new int[] {EGL_CONTEXT_MAJOR_VERSION, coreMajor, EGL_CONTEXT_MINOR_VERSION, coreMinor,
            EGL_CONTEXT_OPENGL_PROFILE_MASK, EGL_CONTEXT_OPENGL_CORE_PROFILE_BIT, EGL_NONE}
        : new int[] {EGL_CONTEXT_OPENGL_PROFILE_MASK,
            EGL_CONTEXT_OPENGL_COMPATIBILITY_PROFILE_BIT, EGL_NONE};

    context = egl.createContext(display, attributes);
    if (context.address() == 0)
      throw new IllegalStateException("EGL : eglCreateContext failed, error 0x"
          + Integer.toHexString(egl.error()));

    makeCurrent();

    used = true;
    initialized = true;

    renderer = glString(GL_RENDERER);
    version = glString(GL_VERSION);
    checkRenderer().ifPresent(Settings::warn);

    Debug.debug(debug, "EGLContext : EGL " + getEGLVersion() + " on " + platform + " platform, "
        + getEGLVendor());
  }

  /** Make the context current on the calling thread, without any draw or read surface. */
  public void makeCurrent() {
    if (!EGL.get().makeCurrent(display, context))
      throw new IllegalStateException("EGL : eglMakeCurrent failed, error 0x"
          + Integer.toHexString(EGL.get().error()));
  }

  /** Release the context from the calling thread. */
  public void release() {
    EGL.get().makeCurrent(display, MemorySegment.NULL);
  }

  /** @return true if this context is current on the calling thread. */
  public boolean isCurrent() {
    return context.address() != 0
        && EGL.get().currentContext().address() == context.address();
  }

  @Override
  public void destroy() {
    if (!EGL.isLoaded())
      return;
    EGL egl = EGL.get();
    if (context.address() != 0) {
      if (isCurrent())
        release();
      egl.destroyContext(display, context);
    }
    // The display is not terminated : eglGetPlatformDisplay returns the same display to all the
    // contexts of the process, and eglTerminate would invalidate the contexts of other canvases.

    context = MemorySegment.NULL;
    display = MemorySegment.NULL;
    initialized = false;
  }

  /** @return the OpenGL renderer, e.g. "zink Vulkan 1.4(llvmpipe...)", null before {@link #init()}. */
  public String getRenderer() {
    return renderer;
  }

  /** @return the OpenGL version, null before {@link #init()}. */
  public String getVersion() {
    return version;
  }

  /** glGetString through eglGetProcAddress : the GL bindings are not needed by the context. */
  protected String glString(int name) {
    MemorySegment glGetString = EGL.get().procAddress("glGetString");
    if (glGetString.address() == 0)
      return null;
    try {
      MethodHandle h = Linker.nativeLinker().downcallHandle(glGetString,
          FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
      MemorySegment value = (MemorySegment) h.invokeExact(name);
      return value.address() == 0 ? null : value.reinterpret(4096).getString(0);
    } catch (Throwable t) {
      return null;
    }
  }

  /**
   * @return a warning if the renderer is not the one requested : on Linux and macOS by
   *         <code>GALLIUM_DRIVER</code>, on Windows by the Mesa driver selected. Mesa falls back to
   *         another driver when the requested one fails, e.g. Zink without Vulkan device.
   */
  protected Optional<String> checkRenderer() {
    OpenGL windows = EGLLibraries.getWindowsOpenGL();
    String requested = requestedDriver();
    String source = windows != null ? NativeLibLoader_windows.OPENGL_PROPERTY + "=" + windows.value()
        : "GALLIUM_DRIVER=" + requested;
    return rendererWarning(requested, source, renderer, Settings.env("LIBGL_ALWAYS_SOFTWARE").isPresent(),
        vulkanDrivers());
  }

  /** The renderer names of the Gallium drivers that can be checked. */
  static final Map<String, String> RENDERERS =
      Map.of("zink", "zink", "llvmpipe", "llvmpipe", "softpipe", "softpipe", "d3d12", "D3D12");

  /**
   * @param requested the Gallium driver requested, null if none.
   * @return a warning if the renderer is not the driver requested, with what may explain it.
   */
  static Optional<String> rendererWarning(String requested, String source, String renderer,
      boolean alwaysSoftware, String vulkanDrivers) {
    if (requested == null)
      return Optional.empty();
    String expected = RENDERERS.get(requested.toLowerCase(java.util.Locale.ROOT));
    if (expected == null || renderer == null || renderer.contains(expected))
      return Optional.empty();

    return Optional.of(source + " requested, but the OpenGL renderer is '" + renderer
        + "' : Mesa fell back to another driver." + driverHints(requested, alwaysSoftware, vulkanDrivers));
  }

  /** @return the Gallium driver requested : GALLIUM_DRIVER, or the Mesa driver on Windows. */
  static String requestedDriver() {
    OpenGL windows = EGLLibraries.getWindowsOpenGL();
    return windows != null ? windows.bundle().substring("mesa-".length())
        : Settings.env("GALLIUM_DRIVER").orElse(null);
  }

  static String vulkanDrivers() {
    return Settings.env("VK_DRIVER_FILES").or(() -> Settings.env("VK_ICD_FILENAMES")).orElse(null);
  }

  /**
   * @return what may explain that the requested driver does not work, empty if nothing is known :
   *         for Zink, a missing Vulkan device or driver.
   */
  static String driverHints(String requested, boolean alwaysSoftware, String vulkanDrivers) {
    if (requested == null || !requested.equalsIgnoreCase("zink"))
      return "";
    StringBuilder hints = new StringBuilder(" GALLIUM_DRIVER=zink needs a Vulkan device.");
    if (!alwaysSoftware)
      hints.append(" Zink only uses a GPU : set LIBGL_ALWAYS_SOFTWARE=1 to let it use a CPU Vulkan"
          + " driver (lavapipe).");
    if (vulkanDrivers != null) {
      for (String file : vulkanDrivers.split(java.io.File.pathSeparator))
        if (!file.isBlank() && !java.nio.file.Files.exists(java.nio.file.Path.of(file)))
          hints.append(" The Vulkan driver " + file + " does not exist.");
      hints.append(" The Vulkan loader ignores VK_DRIVER_FILES in elevated processes"
          + " (administrator on Windows, setuid on Linux).");
    } else {
      hints.append(" Check that a Vulkan driver is installed (e.g. vulkaninfo).");
    }
    return hints.toString();
  }

  /** @return the EGL platform of the display, null before {@link #init()}. */
  public Platform getPlatform() {
    return platform;
  }

  /** @return the EGL version, e.g. "1.5", null before {@link #init()}. */
  public String getEGLVersion() {
    return eglVersion == null ? null : eglVersion[0] + "." + eglVersion[1];
  }

  /** @return the EGL vendor, e.g. "Mesa Project", null before {@link #init()}. */
  public String getEGLVendor() {
    return display.address() == 0 ? null : EGL.get().queryString(display, EGL_VENDOR);
  }

  /** @return the EGL client APIs, e.g. "OpenGL OpenGL_ES", null before {@link #init()}. */
  public String getEGLClientAPIs() {
    return display.address() == 0 ? null : EGL.get().queryString(display, EGL_CLIENT_APIS);
  }
}
