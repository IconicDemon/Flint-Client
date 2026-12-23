package com.flintclient.client.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LightPresetTest {
	@Test
	void integratedOldAndSoftwareGraphicsCountAsWeak() {
		for (String weak : new String[] {"Intel(R) UHD Graphics 620", "Mesa Intel(R) HD Graphics 520 (SKL GT2)", "Intel(R) Iris(R) Xe Graphics",
			"AMD Radeon(TM) Graphics", "AMD Radeon Graphics (renoir, LLVM 15.0.7, DRM 3.49)", "AMD Radeon(TM) Vega 8 Graphics", "AMD Radeon HD 7700 Series",
			"AMD Radeon R7 Graphics", "NVIDIA GeForce GT 1030/PCIe/SSE2", "NVIDIA GeForce GT 730", "NVIDIA GeForce MX150", "NVIDIA GeForce MX450",
			"NVIDIA GeForce GTX 650/PCIe/SSE2", "GeForce 9800 GT/PCIe/SSE2", "llvmpipe (LLVM 15.0.7, 256 bits)", "Microsoft Basic Render Driver",
			"GDI Generic", "Mali-G78", "NVIDIA GeForce 940MX/PCIe/SSE2", "GeForce 920M/PCIe/SSE2", "NVIDIA GeForce 840M", "NVIDIA GeForce 710M",
			"AMD Radeon(TM) RX Vega 11 Graphics", "AMD Radeon RX Vega 10 Graphics", "NV117", "nouveau NVE7"}) {
			assertTrue(LightPreset.weakGpu(weak), weak);
		}
		for (String fine : new String[] {"NVIDIA GeForce RTX 3060/PCIe/SSE2", "NVIDIA GeForce GTX 1050 Ti/PCIe/SSE2", "NVIDIA GeForce GTX 750 Ti",
			"NVIDIA GeForce GTX 1660 SUPER", "AMD Radeon RX 6600", "AMD Radeon RX580", "Radeon RX Vega 56", "AMD Radeon R9 390 Series",
			"AMD Radeon Pro 5500M", "Intel(R) Arc(TM) A770 Graphics", "Apple M1", "Apple M2 Pro", "NVIDIA GeForce GTX 980M/PCIe/SSE2",
			"NVIDIA GeForce GTX 960M", "Radeon RX Vega 64", "AMD Radeon RX Vega M GH Graphics", "NVIDIA GeForce 1050",
			"zink Vulkan 1.3(NVIDIA GeForce RTX 3060 (NVIDIA_PROPRIETARY))", "NVK GA106"}) {
			assertFalse(LightPreset.weakGpu(fine), fine);
		}
	}

	@Test
	void memoryThreadsOrGraphicsMakeAComputerWeak() {
		assertNull(LightPreset.weak(16_000, 12, "NVIDIA GeForce RTX 3060/PCIe/SSE2"), "a gaming PC");
		assertNull(LightPreset.weak(8_100, 8, "NVIDIA GeForce GTX 1050 Ti/PCIe/SSE2"), "8 GB, 8 threads, a real card");
		assertNull(LightPreset.weak(0, 0, null), "nothing known: nothing changed");
		assertEquals("4000 MB of memory", LightPreset.weak(4_000, 8, "NVIDIA GeForce GTX 1050 Ti/PCIe/SSE2"));
		assertEquals("4 processor threads", LightPreset.weak(16_000, 4, "AMD Radeon RX 6600"));
		assertEquals("Intel(R) UHD Graphics 620", LightPreset.weak(8_100, 8, "Intel(R) UHD Graphics 620"));
		assertEquals("6000 MB of memory, 4 processor threads, Intel(R) HD Graphics 4000", LightPreset.weak(6_000, 4, "Intel(R) HD Graphics 4000"));
	}

	@Test
	void theWeakestGetShorterDistances() {
		assertTrue(LightPreset.weakest(4_000, 8, "Intel(R) UHD Graphics 620"));
		assertTrue(LightPreset.weakest(8_000, 2, "Intel(R) UHD Graphics 620"));
		assertTrue(LightPreset.weakest(16_000, 8, "llvmpipe (LLVM 15.0.7, 256 bits)"));
		assertFalse(LightPreset.weakest(8_000, 4, "Intel(R) UHD Graphics 620"));
	}
}
