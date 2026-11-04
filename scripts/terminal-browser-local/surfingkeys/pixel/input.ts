import { clipboard, ClipboardItem, nativeImage } from "electron";
import type { WebContents } from "electron";
import type { EngineKeyEvent, PastedImage, PointerEvent, WheelEvent } from "../react";

export interface InputTarget {
  contents(): WebContents;
  scale(): number;
  focus(): Promise<void> | void;
  cdp(method: string, params?: Record<string, unknown>): Promise<unknown>;
  reportsKeyReleases?: () => boolean;
}

type SendableInputEvent = Parameters<WebContents["sendInputEvent"]>[0];

export class PageInput {
  private readonly target: InputTarget;
  private lastX = 0;
  private lastY = 0;
  private lastSentX = 0;
  private lastSentY = 0;
  private pressed = new Set<"left" | "middle" | "right">();
  private click = { button: "none", at: 0, x: 0, y: 0, count: 0 };
  private activeClickCount = 1;
  private wheelRemainderX = 0;
  private wheelRemainderY = 0;
  private sentKeys = new Map<string, Record<string, unknown>>();
  private superHeld = false;
  private focusGate: Promise<void> | null = null;
  private keyGate: Promise<void> | null = null;

  constructor(target: InputTarget) {
    this.target = target;
  }

  private syncFocus(): Promise<void> | null {
    const pending = this.target.focus();
    if (!pending) return this.focusGate;
    const gate = this.focusGate ? this.focusGate.then(() => pending) : pending;
    this.focusGate = gate;
    void gate.then(() => {
      if (this.focusGate === gate) this.focusGate = null;
    });
    return gate;
  }

  private send(event: SendableInputEvent) {
    const contents = this.target.contents();
    if (this.focusGate) void this.focusGate.then(() => contents.sendInputEvent(event));
    else contents.sendInputEvent(event);
  }

  releaseModifiers() {
    this.superHeld = false;
  }

  private rememberModifiers(event: EngineKeyEvent) {
    this.superHeld =
      event.key === "leftsuper" || event.key === "rightsuper"
        ? event.kind !== "release"
        : !!event.mods.super;
  }

  private pointerModifiers(mods: PointerEvent["mods"]) {
    return this.modifiers(this.superHeld && !mods.super ? { ...mods, super: true } : mods);
  }

  pointer(event: PointerEvent) {
    this.syncFocus();
    const scale = this.target.scale();
    const x = Math.max(0, Math.round(event.x / scale));
    const y = Math.max(0, Math.round(event.y / scale));
    this.lastX = x;
    this.lastY = y;
    const button = event.button === "none" ? undefined : event.button;
    if (event.kind === "down" && button) {
      this.pressed.add(button);
      this.activeClickCount = this.nextClickCount(button, x, y);
    }
    if (event.kind === "up" && button) this.pressed.delete(button);
    const modifiers = this.pointerModifiers(event.mods);
    for (const pressed of this.pressed) modifiers.push(`${pressed}buttondown`);
    this.send({
      type:
        event.kind === "down"
          ? "mouseDown"
          : event.kind === "up"
            ? "mouseUp"
            : "mouseMove",
      x,
      y,
      movementX: x - this.lastSentX,
      movementY: y - this.lastSentY,
      button,
      clickCount: event.kind === "move" ? 0 : this.activeClickCount,
      modifiers,
    });
    this.lastSentX = x;
    this.lastSentY = y;
  }

  wheel(event: WheelEvent) {
    this.syncFocus();
    if (event.mods.ctrl && event.precise) {
      this.pinch(event);
      return;
    }
    if (!event.precise) {
      this.wheelTick(event);
      return;
    }
    const scale = this.target.scale();
    this.wheelRemainderX += -event.deltaX / scale;
    this.wheelRemainderY += -event.deltaY / scale;
    const deltaX = wholeDelta(this.wheelRemainderX);
    const deltaY = wholeDelta(this.wheelRemainderY);
    this.wheelRemainderX -= deltaX;
    this.wheelRemainderY -= deltaY;
    if (deltaX === 0 && deltaY === 0) return;
    this.send({
      type: "mouseWheel",
      x: this.lastX,
      y: this.lastY,
      deltaX,
      deltaY,
      wheelTicksX: deltaX / 40,
      wheelTicksY: deltaY / 40,
      hasPreciseScrollingDeltas: true,
      canScroll: true,
      modifiers: this.pointerModifiers(event.mods),
    });
  }


  private wheelTick(event: WheelEvent) {
    const ticksX = -Math.sign(event.deltaX);
    const ticksY = -Math.sign(event.deltaY);
    if (ticksX === 0 && ticksY === 0) return;
    const step = WHEEL_DETENT_PX;
    this.send({
      type: "mouseWheel",
      x: this.lastX,
      y: this.lastY,
      deltaX: ticksX * step,
      deltaY: ticksY * step,
      wheelTicksX: ticksX,
      wheelTicksY: ticksY,
      hasPreciseScrollingDeltas: false,
      canScroll: true,
      modifiers: this.pointerModifiers(event.mods),
    });
  }

  private pinch(event: WheelEvent) {
    const pinchScale = 1 - event.deltaY / 100;
    if (pinchScale <= 0) return;
    this.send({
      type: "mouseWheel",
      x: this.lastX,
      y: this.lastY,
      deltaX: 0,
      deltaY: 100 * Math.log(pinchScale),
      wheelTicksX: 0,
      wheelTicksY: pinchScale > 1 ? 1 : -1,
      hasPreciseScrollingDeltas: true,
      canScroll: true,
      modifiers: ["ctrl"],
    });
  }

  key(event: EngineKeyEvent) {
    this.rememberModifiers(event);
    this.enqueueKey(() => this.dispatchKey(event));
  }

  private enqueueKey(dispatch: () => Promise<void> | void) {
    const pending = this.keyGate ? this.keyGate.then(dispatch) : dispatch();
    if (!pending) return;
    const gate = pending.catch(() => {});
    this.keyGate = gate;
    void gate.then(() => {
      if (this.keyGate === gate) this.keyGate = null;
    });
  }

  private async dispatchKey(event: EngineKeyEvent) {
    const info = cdpKey(event);
    if (event.kind === "release") {
      const held = this.sentKeys.get(event.key);
      if (!held) return;
      this.sentKeys.delete(event.key);
      await this.target.cdp("Input.dispatchKeyEvent", {
        type: "keyUp", ...held, modifiers: cdpModifiers(event.mods),
      });
      return;
    }
    await this.syncFocus();
    if (!info) {
      if (event.text) await this.target.cdp("Input.insertText", { text: event.text });
      return;
    }
    const base = { ...info, modifiers: cdpModifiers(event.mods) };
    const holdUntilRelease = !!this.target.reportsKeyReleases?.();
    if (holdUntilRelease) this.sentKeys.set(event.key, base);
    const commands = process.platform === "darwin" ? editingCommands(event) : null;
    await this.target.cdp("Input.dispatchKeyEvent", {
      type: "rawKeyDown", ...base, autoRepeat: event.kind === "repeat",
      ...(commands ? { commands } : {}),
    });
    const text = event.key === "enter" ? "\r" : event.text;
    if (text && !commands && !event.mods.ctrl && !event.mods.super && !event.mods.alt) {
      await this.target.cdp("Input.dispatchKeyEvent", { type: "char", ...base, text });
    }
    if (!holdUntilRelease) {
      await this.target.cdp("Input.dispatchKeyEvent", { type: "keyUp", ...base });
    }
  }

  paste(text: string) {
    clipboard.writeText(text);
    if (process.platform === "darwin") {
      this.enqueueKey(() => this.dispatchPaste());
      return;
    }
    this.syncFocus();
    this.target.contents().paste();
  }


  async selectionText(): Promise<string> {
    for (const frame of this.target.contents().mainFrame.framesInSubtree) {
      const text = await frame.executeJavaScript(SELECTION_SNIPPET).catch(() => "");
      if (typeof text === "string" && text) return text;
    }
    return "";
  }

  async pasteImage(image: PastedImage): Promise<void> {
    this.syncFocus();
    switch (image.source) {
      case "clipboard":
        this.target.contents().paste();
        return;
      case "osc":
      case "file": {
        const staged = nativeImage.createFromPath(image.path);
        if (staged.isEmpty()) return;
        const png = new Blob([new Uint8Array(staged.toPNG())], { type: "image/png" });
        await clipboard.write([new ClipboardItem({ "image/png": png })]);
        this.target.contents().paste();
        return;
      }
    }
  }

  releaseKeys() {
    this.enqueueKey(() => this.dispatchKeyReleases());
  }

  private async dispatchKeyReleases() {
    const held = [...this.sentKeys.values()];
    this.sentKeys.clear();
    for (const base of held) {
      await this.target.cdp("Input.dispatchKeyEvent", { type: "keyUp", ...base, modifiers: 0 });
    }
  }

  private async dispatchPaste() {
    const base = {
      key: "v",
      code: "KeyV",
      windowsVirtualKeyCode: 86,
      nativeVirtualKeyCode: 86,
      modifiers: 4,
    };
    await this.syncFocus();
    await this.target.cdp("Input.dispatchKeyEvent", {
      type: "rawKeyDown",
      ...base,
      commands: ["Paste"],
    });
    await this.target.cdp("Input.dispatchKeyEvent", { type: "keyUp", ...base });
  }

  private nextClickCount(button: "left" | "middle" | "right", x: number, y: number) {
    const now = Date.now();
    const close = Math.abs(x - this.click.x) <= 4 && Math.abs(y - this.click.y) <= 4;
    const count = this.click.button === button && now - this.click.at <= 500 && close
      ? Math.min(this.click.count + 1, 3)
      : 1;
    this.click = { button, at: now, x, y, count };
    return count;
  }

  private modifiers(mods: { shift: boolean; alt: boolean; ctrl: boolean; super: boolean }) {
    const result: Electron.InputEvent["modifiers"] = [];
    if (mods.shift) result.push("shift");
    if (mods.alt) result.push("alt");
    if (mods.ctrl) result.push("ctrl");
    if (mods.super) result.push("meta");
    return result;
  }
}

const SELECTION_SNIPPET = `(() => {
  const el = document.activeElement;
  try {
    if (el && "selectionStart" in el && el.selectionStart !== el.selectionEnd) {
      return el.value.slice(el.selectionStart, el.selectionEnd);
    }
  } catch {}
  return String(getSelection() ?? "");
})()`;


const WHEEL_DETENT_PX = process.platform === "darwin" ? 40 : 120;

function wholeDelta(value: number) {
  return value < 0 ? Math.ceil(value) : Math.floor(value);
}

function cdpModifiers(mods: { shift: boolean; alt: boolean; ctrl: boolean; super: boolean }) {
  return (
    (mods.alt ? 1 : 0) | (mods.ctrl ? 2 : 0) | (mods.super ? 4 : 0) | (mods.shift ? 8 : 0)
  );
}

const SPECIAL_KEYS: Record<string, [string, number]> = {
  enter: ["Enter", 13], backspace: ["Backspace", 8], tab: ["Tab", 9],
  escape: ["Escape", 27], delete: ["Delete", 46], insert: ["Insert", 45],
  left: ["ArrowLeft", 37], up: ["ArrowUp", 38], right: ["ArrowRight", 39], down: ["ArrowDown", 40],
  home: ["Home", 36], end: ["End", 35], pageup: ["PageUp", 33], pagedown: ["PageDown", 34],
};

const PUNCTUATION_KEYS: [string, string, number][] = [
  [";:", "Semicolon", 186], ["=+", "Equal", 187], [",<", "Comma", 188],
  ["-_", "Minus", 189], [".>", "Period", 190], ["/?", "Slash", 191],
  ["`~", "Backquote", 192], ["[{", "BracketLeft", 219], ["\\|", "Backslash", 220],
  ["]}", "BracketRight", 221], ["'\"", "Quote", 222],
];

function cdpKey(event: EngineKeyEvent): Record<string, unknown> | null {
  const raw = event.key;
  const special = SPECIAL_KEYS[raw];
  if (special) return { key: special[0], code: special[0], windowsVirtualKeyCode: special[1] };
  const modifier = /^(left|right)(shift|control|alt|super)$/.exec(raw);
  if (modifier) {
    const names: Record<string, [string, number]> = {
      shift: ["Shift", 16], control: ["Control", 17], alt: ["Alt", 18], super: ["Meta", 91],
    };
    const [key, windowsVirtualKeyCode] = names[modifier[2]]!;
    const right = modifier[1] === "right";
    return { key, code: `${key}${right ? "Right" : "Left"}`, windowsVirtualKeyCode, location: right ? 2 : 1 };
  }
  if (/^f([1-9]|1[0-9]|2[0-4])$/.test(raw)) {
    return { key: raw.toUpperCase(), code: raw.toUpperCase(), windowsVirtualKeyCode: 111 + Number(raw.slice(1)) };
  }
  if ([...raw].length !== 1) return null;
  const key = event.text && [...event.text].length === 1
    ? event.text : event.mods.shift ? raw.toUpperCase() : raw;
  if (/^[a-z]$/i.test(raw)) {
    return { key, code: `Key${raw.toUpperCase()}`, windowsVirtualKeyCode: raw.toUpperCase().charCodeAt(0) };
  }
  const digit = "0123456789".indexOf(raw);
  const shiftedDigit = ")!@#$%^&*(".indexOf(raw);
  if (digit >= 0 || shiftedDigit >= 0) {
    const n = digit >= 0 ? digit : shiftedDigit;
    return { key, code: `Digit${n}`, windowsVirtualKeyCode: 48 + n };
  }
  if (raw === " ") return { key, code: "Space", windowsVirtualKeyCode: 32 };
  const punctuation = PUNCTUATION_KEYS.find(([characters]) => characters.includes(raw));
  if (punctuation) return { key, code: punctuation[1], windowsVirtualKeyCode: punctuation[2] };
  return { key };
}

function editingCommands(event: EngineKeyEvent): string[] | null {
  const { key, mods } = event;
  if (mods.ctrl) return controlEditingCommands(event);
  const select = mods.shift ? "AndModifySelection" : "";
  if (key === "backspace") {
    if (mods.super) return ["deleteToBeginningOfLine"];
    if (mods.alt) return ["deleteWordBackward"];
    return null;
  }
  if (key === "b" && mods.alt && !mods.super) return [`moveWordLeft${select}`];
  if (key === "f" && mods.alt && !mods.super) return [`moveWordRight${select}`];
  if (key === "left" || key === "right") {
    const end = key === "left" ? "moveToLeftEndOfLine" : "moveToRightEndOfLine";
    const word = key === "left" ? "moveWordLeft" : "moveWordRight";
    if (mods.super) return [`${end}${select}`];
    if (mods.alt) return [`${word}${select}`];
    return null;
  }
  if (key === "up" || key === "down") {
    const edge = key === "up" ? "moveToBeginningOfDocument" : "moveToEndOfDocument";
    if (mods.super && !mods.alt) return [`${edge}${select}`];
    return null;
  }
  if (mods.super && !mods.alt && !mods.shift && key === "a") return ["selectAll"];
  if (mods.super && !mods.alt && key === "z") return [mods.shift ? "redo" : "undo"];
  if (mods.super && !mods.alt && !mods.shift && key === "c") return ["Copy"];
  if (mods.super && !mods.alt && !mods.shift && key === "x") return ["Cut"];
  return null;
}

function controlEditingCommands(event: EngineKeyEvent): string[] | null {
  const { key, mods } = event;
  if (mods.super || mods.alt) return null;
  const select = mods.shift ? "AndModifySelection" : "";
  switch (key) {
    case "a":
      return [`moveToLeftEndOfLine${select}`];
    case "e":
      return [`moveToRightEndOfLine${select}`];
    case "b":
      return [`moveLeft${select}`];
    case "f":
      return [`moveRight${select}`];
    case "d":
      return ["deleteForward"];
    case "k":
      return ["deleteToEndOfLine"];
    case "w":
      return ["deleteWordBackward"];
    case "u":
      return ["deleteToBeginningOfLine"];
    default:
      return null;
  }
}
