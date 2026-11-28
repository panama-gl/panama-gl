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
import panamagl.platform.egl.PanamaEGLFactory;
import panamagl.platform.egl.PanamaEGLFactory.VulkanOverMetal;

/**
 * macOS : the scenes rendered with OpenGL over Vulkan over <b>Metal</b> : an EGL context on Mesa
 * Zink, whose Vulkan driver is implemented over Metal by KosmicKrisp (Mesa) or MoltenVK. The driver
 * is chosen in Java with {@link PanamaEGLFactory#zinkOverMetal(VulkanOverMetal)}.
 *
 * <pre>
 * brew install mesa mesa-glu vulkan-loader molten-vk
 * java ... demos.panamagl.egl.DemoEGL_Metal                # Zink over KosmicKrisp over Metal
 * java ... demos.panamagl.egl.DemoEGL_Metal --moltenvk     # Zink over MoltenVK over Metal
 * </pre>
 *
 * <p>Experimental : on GitHub runners, KosmicKrisp finds no Metal device usable by Vulkan, and
 * MoltenVK lacks the nullDescriptor feature that Zink requires ; EGL then fails to initialize, and
 * PanamaGL explains it. Exits with status 1 if the renderer is not Zink.
 *
 * VM ARGS : --enable-native-access=ALL-UNNAMED
 */
public class DemoEGL_Metal {
  public static void main(String[] args) throws Exception {
    List<String> a = Arrays.asList(args);
    VulkanOverMetal driver = a.contains("--moltenvk") ? VulkanOverMetal.MOLTENVK : VulkanOverMetal.KOSMICKRISP;
    String dir = a.stream().filter(s -> !s.startsWith("--")).findFirst().orElse("target/egl-metal");

    PanamaEGLFactory factory = new PanamaEGLFactory().zinkOverMetal(driver);
    System.exit(DemoEGL_Vulkan.render(factory, new File(dir), "zink") ? 0 : 1);
  }
}
