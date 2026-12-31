#!/usr/bin/env python3
"""Structural regression of the real host/settings integration (not device rendering)."""
from pathlib import Path
import sys
root = Path(sys.argv[1]) / "compositor/src/bin/deniald"
entry = (root / "host_session.rs").read_text()
assert "OutputControlServer::start_host_settings(" in entry
assert "control_server.as_ref().map(OutputControlServer::socket_path_os_string)" in entry
assert "state.receive_control(request);" in entry
assert "output_control:control_publisher.clone()" in entry
assert "synchronize_authentication_boundary(&mut state)" in entry
assert entry.index("state.secure_session_locked()") < entry.index("synchronize_settings(&mut runtime,&mut state)")
assert "reply.send(Err(OutputControlFailure::new(\"locked\"" in entry
assert "synchronize_flutter_scene(control_publisher.as_ref(),&mut runtime,&mut state)" in entry
for capability in "apply enable position mode scale transform scrolling_layout_axis adaptive_sync dpms mirror ten_bit persistent".split():
    assert f"{capability}: false" in entry
server = (root / "output_control.rs").read_text()
assert "Permissions::from_mode(0o600)" in server
assert "DirBuilder::new().mode(0o700)" in server
guard = server[server.index("fn host_settings_method_supported"):server.index("fn handle_connection(")]
assert all(f'"{m}"' in guard for m in ["settings.document.get", "settings.document.apply", "settings.document.subscribe", "wallpaper.status", "outputs.get"])
assert not any(f'"{m}"' in guard for m in ["outputs.apply", "audio.set", "brightness.set"])
assert "if publisher.host_settings_only && !host_settings_method_supported(&request.method)" in server
settings = (root / "flutter_settings_sync.rs").read_text()
assert "synchronize_control_settings(runtime, events)?" in settings
assert "prepare_shell_update(expected_revision, document)" in settings
assert "frontend.settings.commit(prepared)" in settings
assert "publish_settings_document(events)?" in settings
assert "runtime.send_settings_document_response(" in settings
print("PASS: real private settings socket, revision/commit/Flutter publication, lock rejection and hardware capability boundary")
