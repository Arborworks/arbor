import * as arbor from "./arbor";

// Demo wasm mod: /wasmhello answers the sender, and a protected box (x 400..415, z 400..415) survives explosions:
// a blast centred inside it is cancelled outright, a blast next to it only loses the blocks that are inside it.
const MIN_X: i32 = 400, MAX_X: i32 = 415, MIN_Z: i32 = 400, MAX_Z: i32 = 415;

function inBox(x: i32, z: i32): bool {
  return x >= MIN_X && x <= MAX_X && z >= MIN_Z && z <= MAX_Z;
}

export const abi_version: i32 = 1;

export function on_load(): void {
  arbor.registerCommand("wasmhello", 1);
  arbor.subscribe(arbor.EVENT_BEFORE_EXPLOSION);
  arbor.log("assemblyscript demo loaded");
}

export function on_command(id: i32): void {
  if (id == 1) {
    arbor.reply("Hello from WebAssembly (AssemblyScript), " + arbor.senderName() + "!");
  }
}

export function on_before_explosion(): void {
  const cx = arbor.explosion.center(0), cz = arbor.explosion.center(2);
  if (inBox(cx, cz)) {
    arbor.explosion.cancel();
    arbor.log("cancelled explosion at " + cx.toString() + ", " + cz.toString() + " (protected box)");
    return;
  }
  if (cx < MIN_X - 12 || cx > MAX_X + 12 || cz < MIN_Z - 12 || cz > MAX_Z + 12) return; // too far away to touch the box
  const n = arbor.explosion.blockCount();
  let spared = 0;
  for (let i = 0; i < n; i++) {
    if (inBox(arbor.explosion.blockCoord(i, 0), arbor.explosion.blockCoord(i, 2))) {
      arbor.explosion.removeBlock(i);
      spared++;
    }
  }
  if (spared > 0) {
    arbor.log("explosion at " + cx.toString() + ", " + cz.toString() + " spared " + spared.toString() + " protected block(s)");
  }
}
