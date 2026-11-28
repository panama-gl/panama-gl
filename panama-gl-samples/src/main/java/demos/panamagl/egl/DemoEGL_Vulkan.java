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
package demos.panamagl.egl;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;
import demos.panamagl.rendering.RenderingBackend;
import demos.panamagl.rendering.Scene;
import demos.panamagl.rendering.SceneRenderer;
import demos.panamagl.rendering.Scenes;
import panamagl.platform.egl.PanamaEGLFactory;

/**
 * The scenes rendered with OpenGL over <b>Vulkan</b> : an EGL context on Mesa Zink, on Linux,
 * macOS and Windows. The driver is chosen in Java with {@link PanamaEGLFactory#zink(boolean)},
 * without environment variable to set before starting the JVM.
 *
 * <pre>
 * java ... demos.panamagl.egl.DemoEGL_Vulkan              # the Vulkan driver of the GPU
 * java ... demos.panamagl.egl.DemoEGL_Vulkan --cpu        # lavapipe, Vulkan on the CPU (no GPU needed)
 * java ... demos.panamagl.egl.DemoEGL_Vulkan --cpu target/vulkan   # output folder
 * </pre>
 *
 * Needs a Vulkan loader and driver : on Linux 'apt install libvulkan1 mesa-vulkan-drivers' (lavapipe)
 * or the GPU driver ; on Windows the Mesa of panama-gl-bindings-windows-mesa (zink and lavapipe) and
 * vulkan-1.dll (GPU driver or Vulkan Runtime) ; on macOS see {@link DemoEGL_Metal}.
 *
 * <p>Exits with status 1 if the renderer is not Zink : Mesa fell back to another driver, as PanamaGL
 * also reports with a warning.
 *
 * VM ARGS : --enable-native-access=ALL-UNNAMED
 */
public class DemoEGL_Vulkan {
  public static void main(String[] args) throws Exception {
    List<String> a = Arrays.asList(args);
    boolean cpu = a.contains("--cpu");
    String dir = a.stream().filter(s -> !s.startsWith("--")).findFirst().orElse("target/egl-vulkan");

    PanamaEGLFactory factory = new PanamaEGLFactory().zink(cpu);
    System.exit(render(factory, new File(dir), "zink") ? 0 : 1);
  }

  /**
   * Render every scene with the factory and save the images, named after the backend.
   *
   * @return true if the renderer contains the expected word, e.g. "zink".
   */
  static boolean render(PanamaEGLFactory factory, File dir, String expected) throws Exception {
    dir.mkdirs();
    try (SceneRenderer renderer = new SceneRenderer(factory)) {
      RenderingBackend backend = new RenderingBackend(renderer.getContext(), renderer.getProfile());
      System.out.println("Backend  : " + backend);
      for (var supplier : Scenes.all()) {
        Scene scene = supplier.get();
        SceneRenderer.Rendering r = renderer.render(scene, 480, 360);
        File file = new File(dir, backend.getName(scene.getName()) + ".png");
        ImageIO.write(r.image(), "png", file);
        System.out.printf("%-16s %8.1f ms per frame  %s%n", scene.getName(), r.msPerFrame(), file);
      }
      String rendererName = renderer.getProfile().getRenderer();
      boolean ok = rendererName.toLowerCase().contains(expected);
      System.out.println((ok ? "Renders with " : "NOT rendered with ") + expected + " : " + rendererName);
      return ok;
    }
  }
}
