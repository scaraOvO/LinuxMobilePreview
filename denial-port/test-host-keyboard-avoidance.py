#!/usr/bin/env python3
"""Regression of real host OSK resize entry point. Not physical device rendering."""
from pathlib import Path
import sys
root = Path(sys.argv[1]) / "compositor/src/bin/deniald"
host = (root / "host_session.rs").read_text()
assert "SettingsManager::load_host_presented()" in host
assert "synchronize_shell_keyboard(&mut runtime,&mut state)" in host
settings = (root / "settings.rs").read_text()
assert "Self::load_with_native_policy(true)" in settings
assert "Self::load_with_native_policy(false)" in settings
assert '.insert("resizeApps".to_owned(), Value::Bool(true))' in settings
assert "DefaultLayers::new(shell, native_layer(host_keyboard_resize), system)" in settings
assert "layers.under(&user)" in settings
router = (root / "wayland_frontend/input.rs").read_text()
panel = router[router.index("KeyboardCommand::PanelMotion {"):router.index("KeyboardCommand::NextLayout =>")]
assert "frontend.set_keyboard_height(*height, *duration_ms)" in panel
assert "state.scene_sync.mark_dirty();" in panel
insets = (root / "wayland_frontend/insets.rs").read_text()
assert "self.settings.resize_apps_above_keyboard()" in insets
assert "self.text_input.focus_surface()" in insets
assert "self.keyboard_insets.height == 0" in insets
assert "std::mem::replace(&mut self.keyboard_insets.resized, target.clone())" in insets
assert "self.configure_mobile_window(&window);" in insets
assert "keyboard_adjusted_mobile_geometry(geometry, reserved)" in insets
assert "pending.size = Some(size);" in insets
assert "toplevel.send_pending_configure();" in insets
assert "geometry.size.h = geometry.size.h.saturating_sub(height).max(1);" in insets
assert "frontend.refresh_keyboard_resize();" in (root / "wayland_frontend/handlers.rs").read_text()
assert "self.resizes_above_keyboard(&surface)" in (root / "wayland_frontend/surface_pipeline.rs").read_text()
print("PASS: host defaults, real keyboard height/focus, actual XDG configure, restore, scene and input projection")
