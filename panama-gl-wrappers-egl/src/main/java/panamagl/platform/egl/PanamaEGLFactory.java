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

import panamagl.Debug;
import panamagl.factory.APanamaGLFactory;
import panamagl.offscreen.FBO;
import panamagl.offscreen.FBOReader;
import panamagl.offscreen.OffscreenRenderer;
import panamagl.opengl.AGL;
import panamagl.opengl.GL;
import panamagl.opengl.GLContext;
import java.nio.file.Path;
import panamagl.platform.NativeEnvironment;
import panamagl.platform.Platform;
import panamagl.platform.Settings;
import panamagl.platform.windows.NativeLibLoader_windows;
import panamagl.platform.egl.EGLLibraries.OS;
import panamagl.platform.linux.FBO_linux;
import panamagl.platform.linux.GL_linux;
import panamagl.platform.windows.FBO_windows;

/**
 * The factory of {@link EGLContext}s, on Linux, macOS and Windows. It is never selected by the OS :
 * only by name, with <code>-Dpanamagl.factory=egl</code> or <code>PANAMAGL_FACTORY=egl</code> (see
 * {@link panamagl.factory.PanamaGLFactory#select()}), or created directly.
 *
 * <h2>GL bindings : chosen by ABI, not by OS</h2>
 *
 * The OpenGL functions are those of the library EGL is used with (see {@link EGLLibraries}), always
 * resolved by {@link GLFunctionLoader_egl}. The GL binding is the one generated for the C ABI of
 * that library :
 *
 * <ul>
 * <li>Linux and macOS : <code>GL_linux</code> and <code>FBO_linux</code>, generated from the headers
 * of Khronos with LP64 types. Mesa on macOS uses these headers too, not those of Apple, whose
 * <code>GLhandleARB</code> is a pointer : <code>GL_macOS</code> is the binding of the OpenGL
 * framework of Apple only (CGL).</li>
 * <li>Windows : {@link GL_windows_egl} and <code>FBO_windows</code>, with the LLP64 types of
 * Windows (a C <code>long</code> has 32 bits). <code>GL_windows_egl</code> resolves every function
 * with <code>eglGetProcAddress</code>, OpenGL 1.x included : the Mesa builds for Windows are
 * monolithic, <code>libEGL.dll</code> and <code>opengl32.dll</code> each contain their own copy of
 * Mesa, and a function of <code>opengl32.dll</code> does not see the context made current by
 * <code>libEGL.dll</code>. GLU : the matrices ({@link GLU_java}) and the quadrics
 * ({@link GLU_quadrics}) are available, implemented in Java.</li>
 * </ul>
 *
 * The module depends on the wrappers of the three OS, so that its jar alone runs on any of them, as
 * <code>panama-gl-wrappers-all</code>, which contains it.
 *
 * <h2>Choosing the driver of Mesa in Java</h2>
 *
 * Instead of environment variables set before starting the JVM, the driver can be chosen in Java,
 * before the first context : {@link #llvmpipe()}, {@link #zink(boolean)} (OpenGL over Vulkan), or
 * {@link #zinkOverMetal(VulkanOverMetal)} (OpenGL over Vulkan over Metal, on macOS). They set the
 * variables Mesa and the Vulkan loader read in the environment of the process (see
 * {@link NativeEnvironment}), or the Mesa bundle on Windows.
 *
 * <pre>
 * PanamaGLFactory factory = new PanamaEGLFactory().zink(true); // Zink on lavapipe (CPU)
 * </pre>
 */
public class PanamaEGLFactory extends APanamaGLFactory {
  protected boolean debug = Debug.check(PanamaEGLFactory.class);

  protected EGLContext context;

  /** The Vulkan drivers implemented over Metal, on macOS. */
  public enum VulkanOverMetal {
    /** KosmicKrisp, the Vulkan driver of Mesa over Metal (Homebrew : mesa). */
    KOSMICKRISP,
    /** MoltenVK, of the Khronos Vulkan SDK (Homebrew : molten-vk). */
    MOLTENVK
  }

  /** OpenGL on the CPU : Mesa llvmpipe. */
  public PanamaEGLFactory llvmpipe() {
    checkNoContextYet();
    if (OS.current() == OS.WINDOWS)
      System.setProperty(NativeLibLoader_windows.OPENGL_PROPERTY, "mesa-llvmpipe");
    else
      NativeEnvironment.set("GALLIUM_DRIVER", "llvmpipe");
    return this;
  }

  /**
   * OpenGL over Vulkan with Mesa Zink.
   *
   * @param cpu true to use a Vulkan driver running on the CPU (lavapipe), e.g. without GPU ; false
   *        for the Vulkan driver of the GPU.
   */
  public PanamaEGLFactory zink(boolean cpu) {
    checkNoContextYet();
    if (OS.current() == OS.WINDOWS) {
      System.setProperty(NativeLibLoader_windows.OPENGL_PROPERTY, cpu ? "mesa-zink-lavapipe" : "mesa-zink");
    } else {
      NativeEnvironment.set("GALLIUM_DRIVER", "zink");
      if (cpu)
        NativeEnvironment.set("LIBGL_ALWAYS_SOFTWARE", "1");
    }
    return this;
  }

  /**
   * macOS : OpenGL over Vulkan with Mesa Zink, Vulkan over Metal with the given driver of
   * Homebrew, declared to the Vulkan loader with <code>VK_DRIVER_FILES</code>.
   *
   * @throws UnsupportedOperationException on another OS.
   * @throws IllegalStateException if the Vulkan driver is not installed, telling how to install it.
   */
  public PanamaEGLFactory zinkOverMetal(VulkanOverMetal driver) {
    if (OS.current() != OS.MACOS)
      throw new UnsupportedOperationException("Metal is the graphics API of macOS");
    checkNoContextYet();
    Path icd = icd(driver);
    NativeEnvironment.set("GALLIUM_DRIVER", "zink");
    NativeEnvironment.set("VK_DRIVER_FILES", icd.toString());
    // name read by the Vulkan loaders older than 1.3.207
    NativeEnvironment.set("VK_ICD_FILENAMES", icd.toString());
    return this;
  }

  /** @return the ICD manifest of a Vulkan driver over Metal installed by Homebrew. */
  static Path icd(VulkanOverMetal driver) {
    String homebrew = EGLLibraries.homebrew();
    String cpu = System.getProperty("os.arch").contains("aarch64") ? "aarch64" : "x86_64";
    Path path = driver == VulkanOverMetal.KOSMICKRISP
        ? Path.of(homebrew, "opt/mesa/share/vulkan/icd.d", "kosmickrisp_mesa_icd." + cpu + ".json")
        : Path.of(homebrew, "opt/molten-vk/etc/vulkan/icd.d/MoltenVK_icd.json");
    String install = driver == VulkanOverMetal.KOSMICKRISP
        ? "install it with 'brew install mesa vulkan-loader'"
        : "install it with 'brew install molten-vk vulkan-loader'";
    return Settings.file(null, path, true, "Vulkan driver " + driver + " : " + install).get();
  }

  /** Mesa reads its drivers once, when the first context is created. */
  protected void checkNoContextYet() {
    if (EGLContext.isUsed())
      throw new IllegalStateException("The driver of Mesa must be chosen before the first EGL "
          + "context of the process : Mesa reads it once");
  }

  @Override
  public String getName() {
    return "egl";
  }

  /** Only used when requested by name : EGL never replaces the context API of the OS by default. */
  @Override
  public boolean isAutoSelected() {
    return false;
  }

  @Override
  public boolean matches(Platform platform) {
    return platform.isUnix() || platform.isMac() || platform.isWindows();
  }

  /** @return the binding of the ABI of the OpenGL library used with EGL, resolving with EGL. */
  @Override
  public GL newGL() {
    // Windows : every function from libEGL.dll, as the opengl32.dll of Mesa has its own copy of Mesa
    if (OS.current() == OS.WINDOWS)
      return new GL_windows_egl(new GLFunctionLoader_egl());
    AGL gl = new GL_linux();
    gl.setFunctionLoader(new GLFunctionLoader_egl());
    return gl;
  }

  @Override
  public GLContext newGLContext() {
    context = new EGLContext();
    context.init();
    Debug.debug(debug, "PanamaEGLFactory : " + context.getRenderer() + " / " + context.getVersion());
    return context;
  }

  @Override
  public FBO newFBO(int width, int height) {
    GLFunctionLoader_egl loader = new GLFunctionLoader_egl();
    return OS.current() == OS.WINDOWS ? new FBO_windows(width, height, loader)
        : new FBO_linux(width, height, loader);
  }

  @Override
  public OffscreenRenderer newOffscreenRenderer(FBOReader reader) {
    OffscreenRenderer_egl renderer = new OffscreenRenderer_egl(this, reader);
    if (getThreadRedirect() != null)
      renderer.setThreadRedirect(getThreadRedirect());
    return renderer;
  }

  /** @return the context created by {@link #newGLContext()}, or null. */
  public EGLContext getContext() {
    return context;
  }

  @Override
  public void destroyContext() {
    if (context != null)
      context.destroy();
  }
}
