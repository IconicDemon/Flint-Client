# Compatibility matrix, 2026-12-05 21:40 PST (fp-106-compat b40a5902)

Each run: title screen, new world, Right Shift open/close, quit; hidden, silent, no mouse grab. Run with node qa/compat/run-matrix.mjs [--lines ..] [--sets ..]; table.mjs prints this table. pending = queued, not yet run at report time; n/a = the mod set has no build for that line; - = set not used on that line.

| line | sodium-iris | sodium-extras | vulkan | perf | ornithe |
|---|---|---|---|---|---|
| 26.3 | PASS | pending | n/a (no VulkanMod build) | PASS | - |
| 26.2 | pending | pending | n/a (no VulkanMod build) | pending | - |
| 26.1.2 | pending | pending | PASS | pending | - |
| 1.21.11 | PASS | pending | PASS | PASS | - |
| 1.21.10 | pending | pending | PASS | pending | - |
| 1.21.1 | PASS | pending | PASS | PASS | - |
| 1.19.2 | FAIL (script: Indium needs Fabric API, which the set did not add; not Flint) | pending | PASS | pending | - |
| 1.19 | pending | pending | n/a (no VulkanMod build) | pending | - |
| 1.8.9 | - | - | - | - | pending |

1.19.2 vulkan: first run failed with VulkanMod 0.3.1's own 'Out of stack space' (the same failure without Flint); PASS after b40a5902 (Flint sets a 512 KiB LWJGL stack when VulkanMod is loaded).
