// Calls to the render and syntax check routes of this deployment (same origin, relative paths).

export type Format = "svg" | "png" | "txt";

export const FORMATS: readonly Format[] = ["svg", "png", "txt"];

export interface CheckResult {
  isError: boolean;
  errors: string[];
  diagramType: string;
  errorLocation: string;
}

export interface Rendered {
  /** 200, or 422 when the diagram has errors: the body is then an image of the error. */
  status: number;
  blob: Blob;
  millis: number;
}

export class ApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
  ) {
    super(message);
    this.name = "ApiError";
  }
}

async function errorMessage(response: Response): Promise<string> {
  try {
    const body = (await response.json()) as Partial<CheckResult> & { message?: string };
    if (Array.isArray(body.errors) && body.errors.length > 0) return body.errors.join("\n");
    if (typeof body.message === "string") return body.message;
  } catch {
    // not JSON
  }
  return `The server answered with status ${response.status}`;
}

export async function render(base: string, format: Format, encoded: string, signal: AbortSignal): Promise<Rendered> {
  const started = performance.now();
  const response = await fetch(`${base}${format}/${encoded}`, { signal });
  if (response.status === 200 || response.status === 422) {
    const blob = await response.blob();
    return { status: response.status, blob, millis: Math.round(performance.now() - started) };
  }
  throw new ApiError(await errorMessage(response), response.status);
}

export async function check(base: string, encoded: string, signal: AbortSignal): Promise<CheckResult> {
  const response = await fetch(`${base}check/${encoded}`, { signal });
  if (response.status === 200 || response.status === 422) {
    return (await response.json()) as CheckResult;
  }
  throw new ApiError(await errorMessage(response), response.status);
}

export function imageUrl(base: string, format: Format, encoded: string): string {
  return new URL(`${base}${format}/${encoded}`, location.href).href;
}

export function shareUrl(base: string, encoded: string): string {
  return new URL(`${base}uml/${encoded}`, location.href).href;
}

export function editorUrl(base: string, encoded: string): string {
  return new URL(`${base}#${encoded}`, location.href).href;
}
