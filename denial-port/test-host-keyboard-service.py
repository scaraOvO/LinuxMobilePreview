#!/usr/bin/env python3
"""Structural regression against the real patched host entry point.
Not an input delivery/device test. Fails if the OSK service is lost again.
"""
import pathlib
import sys
root = pathlib.Path(sys.argv[1]) / "compositor/src/bin/deniald"
entry = (root / "host_session.rs").read_text()
loop = entry[entry.index("while !host_deadline_elapsed"):entry.index("if completed==0 {return Err")]
calls = [
    "runtime.process_events(events)?;",
    "flutter_service_sync::synchronize_authentication_boundary(&mut state);",
    "flutter_scene_sync::synchronize_flutter_input_layout(&mut runtime,&mut state)?;",
    "flutter_service_sync::synchronize_shell_keyboard(&mut runtime,&mut state)?;",
    "runtime.process_input_batch(&mut state.flutter_input)?;",
    "state.frontend_mut().display_handle.flush_clients()?;",
]
positions = [loop.index(call) for call in calls]
assert positions == sorted(positions), "OSK service must follow authentication/focus and precede input batch/Wayland flush"
assert all(loop.count(call) == 1 for call in calls), "Each service must run once per loop"
sync = (root / "flutter_service_sync.rs").read_text()
service = sync[sync.index("pub(super) fn synchronize_shell_keyboard("):sync.index("fn deliver_flutter_input_method_transactions(")]
assert "runtime.drain_keyboard_commands().collect::<Vec<_>>()" in service
assert "wayland_frontend::dispatch_shell_keyboard(events, &command)" in service
assert "deliver_flutter_input_method_transactions(runtime, events)?" in service
assert "publish_software_keyboard_state(runtime, events)?" in service
decode = (root / "wire/decode.rs").read_text()
platform = (root / "flutter_runtime/platform_dispatch.rs").read_text()
assert "self.wire.handle(&message.data)" in platform
assert "self.pending_keyboard_commands.push_back(command);" in decode
router = (root / "wayland_frontend/input.rs").read_text()
router = router[router.index("pub(crate) fn dispatch_shell_keyboard("):router.index("fn inject_shell_text_strokes(")]
assert "KeyboardCommand::Text(text)" in router and "inject_shell_text_strokes(" in router
assert "KeyboardCommand::Key { key, ctrl, phase }" in router
assert "KeyboardKeyPhase::Pressed" in router and "KeyboardKeyPhase::Released" in router
assert "inject_shell_key_transition(" in router
assert "commit_shell_keyboard_text(None, text)" in router
print("PASS: actual host event-loop OSK service order, official queue drain, existing native seat/IME dispatcher")
