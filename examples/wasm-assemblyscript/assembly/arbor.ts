// The Arbor wasm ABI, version 1 (see docs/design/polyglot.md). Strings cross the boundary as (pointer, byte length)
// into this module's linear memory, UTF-8. Hand-written for now; a later step generates this file from docs/api-schema.json.

@external("arbor", "log") declare function _log(ptr: usize, len: i32): void;
@external("arbor", "command_register") declare function _commandRegister(ptr: usize, len: i32, id: i32): void;
@external("arbor", "reply") declare function _reply(ptr: usize, len: i32): void;
@external("arbor", "sender_name") declare function _senderName(buf: usize, cap: i32): i32;
@external("arbor", "event_subscribe") declare function _eventSubscribe(event: i32): void;
@external("arbor", "explosion_center") declare function _explosionCenter(axis: i32): i32;
@external("arbor", "explosion_block_count") declare function _explosionBlockCount(): i32;
@external("arbor", "explosion_block") declare function _explosionBlock(index: i32, axis: i32): i32;
@external("arbor", "explosion_remove_block") declare function _explosionRemoveBlock(index: i32): void;
@external("arbor", "explosion_cancel") declare function _explosionCancel(): void;

export const EVENT_BEFORE_EXPLOSION: i32 = 1;

export function log(message: string): void {
  const b = String.UTF8.encode(message);
  _log(changetype<usize>(b), b.byteLength);
}

export function registerCommand(name: string, id: i32): void {
  const b = String.UTF8.encode(name);
  _commandRegister(changetype<usize>(b), b.byteLength, id);
}

export function reply(message: string): void {
  const b = String.UTF8.encode(message);
  _reply(changetype<usize>(b), b.byteLength);
}

export function senderName(): string {
  const buf = new ArrayBuffer(256);
  const n = _senderName(changetype<usize>(buf), 256);
  return String.UTF8.decodeUnsafe(changetype<usize>(buf), n);
}

export function subscribe(event: i32): void { _eventSubscribe(event); }

export namespace explosion {
  export function center(axis: i32): i32 { return _explosionCenter(axis); }
  export function blockCount(): i32 { return _explosionBlockCount(); }
  export function blockCoord(index: i32, axis: i32): i32 { return _explosionBlock(index, axis); }
  export function removeBlock(index: i32): void { _explosionRemoveBlock(index); }
  export function cancel(): void { _explosionCancel(); }
}
