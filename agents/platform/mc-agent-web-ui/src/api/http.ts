/** A refusal of the REST API: the HTTP status and, where the API answered in its own shape, its code. */
export class ApiError extends Error {
    constructor(readonly status: number, readonly code: string, message: string) {
        super(message);
    }
}

/**
 * The one place a request to the server is made: same origin, the namespace as a header when
 * one is chosen, JSON in and out, a refusal as an {@link ApiError}.
 */
export class HttpClient {

    constructor(private readonly namespace: () => string | null) {
    }

    get<T>(path: string): Promise<T> {
        return this.json<T>("GET", path);
    }

    post<T>(path: string, body?: unknown): Promise<T> {
        return this.json<T>("POST", path, body);
    }

    patch<T>(path: string, body: unknown): Promise<T> {
        return this.json<T>("PATCH", path, body);
    }

    delete(path: string): Promise<void> {
        return this.json<void>("DELETE", path);
    }

    /** The raw response, for an event stream; the caller reads and closes the body. */
    async open(method: string, path: string, body?: unknown, signal?: AbortSignal): Promise<Response> {
        const headers: Record<string, string> = { Accept: "text/event-stream, application/json" };
        if (body !== undefined) headers["Content-Type"] = "application/json";
        const namespace = this.namespace();
        if (namespace) headers["X-Mindconnect-Namespace"] = namespace;
        const response = await fetch(path, {
            method, headers, signal, body: body === undefined ? undefined : JSON.stringify(body),
        });
        if (!response.ok) throw await refusal(response);
        return response;
    }

    private async json<T>(method: string, path: string, body?: unknown): Promise<T> {
        const response = await this.open(method, path, body);
        if (response.status === 204) return undefined as T;
        const text = await response.text();
        return (text ? JSON.parse(text) : undefined) as T;
    }
}

async function refusal(response: Response): Promise<ApiError> {
    let code = "failed";
    let message = `${response.status} ${response.statusText}`;
    try {
        const body = await response.json();
        if (typeof body.code === "string") code = body.code;
        if (typeof body.error === "string") message = body.error;
    } catch {
        // Not the API's own refusal (a filter or a proxy answered): the status line says it.
    }
    return new ApiError(response.status, code, message);
}
