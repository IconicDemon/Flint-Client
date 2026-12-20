//! Linux: WebKitGTK (the window's web engine there) with NVIDIA's own driver. Its DMA-BUF renderer is known to give a
//! blank, flickering or very slow window on that driver, or to close it (most of all under Wayland). The older renderer
//! still draws with the GPU, so Flint switches to it on those computers only, and never over a value the player set.

/// The switch WebKitGTK reads when it makes its first web view.
#[cfg(any(target_os = "linux", test))]
const DMABUF_OFF: &str = "WEBKIT_DISABLE_DMABUF_RENDERER";

/// Whether to turn the DMA-BUF renderer off: NVIDIA's kernel driver is loaded and nothing set the switch already.
#[cfg(any(target_os = "linux", test))]
fn wants_dmabuf_off(nvidia_driver: bool, already_set: bool) -> bool {
    nvidia_driver && !already_set
}

/// Called first thing in `run()`, before any thread starts and before the window (WebKitGTK reads the switch once).
pub fn prepare() {
    #[cfg(target_os = "linux")]
    {
        let nvidia = std::path::Path::new("/sys/module/nvidia").exists() || std::path::Path::new("/proc/driver/nvidia/version").exists();
        if wants_dmabuf_off(nvidia, std::env::var_os(DMABUF_OFF).is_some()) {
            std::env::set_var(DMABUF_OFF, "1");
            eprintln!("[flint] NVIDIA driver: the window draws with WebKitGTK's older renderer ({DMABUF_OFF}=1)");
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_dmabuf_renderer_goes_off_only_on_nvidia_s_driver_and_never_over_the_player_s_own_value() {
        assert!(wants_dmabuf_off(true, false));
        assert!(!wants_dmabuf_off(true, true), "the player's own value stays");
        assert!(!wants_dmabuf_off(false, false), "other drivers keep the faster renderer");
        assert!(!wants_dmabuf_off(false, true));
        assert_eq!(DMABUF_OFF, "WEBKIT_DISABLE_DMABUF_RENDERER");
    }
}
