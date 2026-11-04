export interface ExtensionTab {
  id: number;
  index: number;
  windowId: number;
  url: string;
  title: string;
  active: boolean;
  highlighted: boolean;
  pinned: boolean;
  incognito: boolean;
  status: "loading" | "complete";
}

export interface ExtensionTabHost {
  key: string;
  tabs(): ExtensionTab[];
  create(url?: string, active?: boolean): Promise<ExtensionTab>;
  remove(id: number): boolean;
  update(id: number, properties: { active?: boolean; url?: string }): boolean;
  setClipboard(text: string): void;
}

export interface TabRequest {
  op: string;
  args: unknown[];
  senderTabId?: number;
}

function object(value: unknown): Record<string, unknown> {
  return value && typeof value === "object" && !Array.isArray(value)
    ? value as Record<string, unknown>
    : {};
}

function matchesUrl(url: string, pattern: string): boolean {
  if (pattern === "<all_urls>") return true;
  const escaped = pattern.replace(/[.+?^${}()|[\]\\]/g, "\\$&").replace(/\*/g, ".*");
  return new RegExp(`^${escaped}$`).test(url);
}

export class ExtensionTabs {
  private readonly hosts = new Set<ExtensionTabHost>();
  private readonly owners = new Map<number, ExtensionTabHost>();

  register(host: ExtensionTabHost): () => void {
    this.hosts.add(host);
    return () => {
      this.hosts.delete(host);
      for (const [id, owner] of this.owners) if (owner === host) this.owners.delete(id);
    };
  }

  private owner(request: TabRequest): ExtensionTabHost {
    for (const host of this.hosts) {
      for (const tab of host.tabs()) this.owners.set(tab.id, host);
    }
    if (request.senderTabId !== undefined) {
      const owner = this.owners.get(request.senderTabId);
      if (!owner) throw new Error(`No tab with id ${request.senderTabId}`);
      return owner;
    }
    if (typeof request.args[0] === "number" && request.op !== "query") {
      const owner = [...this.hosts].find((host) => host.tabs().some((tab) => tab.id === request.args[0]));
      if (owner) return owner;
    }
    if (this.hosts.size === 1) return [...this.hosts][0];
    throw new Error("A sender tab is required to choose a terminal browser session");
  }

  async dispatch(request: TabRequest): Promise<unknown> {
    if (!Array.isArray(request.args)) throw new Error("Tab arguments must be an array");
    const host = this.owner(request);
    const tabById = (id: unknown): ExtensionTab => {
      const tab = host.tabs().find((candidate) => candidate.id === id);
      if (!tab) throw new Error(`No tab with id ${String(id)}`);
      return tab;
    };
    switch (request.op) {
      case "clipboard":
        if (typeof request.args[0] !== "string") throw new Error("Clipboard text must be a string");
        host.setClipboard(request.args[0]);
        return null;
      case "query": {
        const filter = object(request.args[0]);
        return host.tabs().filter((tab) => {
          for (const key of ["active", "pinned", "highlighted", "index", "windowId", "status"] as const) {
            if (filter[key] !== undefined && filter[key] !== tab[key]) return false;
          }
          if (filter.url !== undefined) {
            const patterns = Array.isArray(filter.url) ? filter.url : [filter.url];
            if (!patterns.some((pattern) => typeof pattern === "string" && matchesUrl(tab.url, pattern))) return false;
          }
          return true;
        });
      }
      case "get":
        return tabById(request.args[0]);
      case "create": {
        const properties = object(request.args[0]);
        if (properties.url !== undefined && typeof properties.url !== "string") throw new Error("Tab URL must be a string");
        return host.create(properties.url as string | undefined, properties.active !== false);
      }
      case "remove": {
        const ids = Array.isArray(request.args[0]) ? request.args[0] : [request.args[0]];
        for (const id of ids) tabById(id);
        for (const id of ids) if (!host.remove(id as number)) throw new Error(`No tab with id ${String(id)}`);
        return null;
      }
      case "update": {
        const id = typeof request.args[0] === "number" ? request.args[0] : request.senderTabId;
        const properties = object(typeof request.args[0] === "number" ? request.args[1] : request.args[0]);
        tabById(id);
        if (properties.url !== undefined && typeof properties.url !== "string") throw new Error("Tab URL must be a string");
        if (!host.update(id as number, properties)) throw new Error(`Cannot update tab ${String(id)}`);
        return tabById(id);
      }
      case "duplicate": {
        const tab = tabById(request.args[0]);
        return host.create(tab.url, true);
      }
      case "move": {
        const ids = Array.isArray(request.args[0]) ? request.args[0] : [request.args[0]];
        const tabs = ids.map(tabById);
        return Array.isArray(request.args[0]) ? tabs : tabs[0];
      }
      default:
        throw new Error(`Unsupported tab operation: ${request.op}`);
    }
  }
}

export const extensionTabs = new ExtensionTabs();
