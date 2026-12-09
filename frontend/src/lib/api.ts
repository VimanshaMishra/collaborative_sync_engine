import type {
  ApiErrorBody,
  AuthResponse,
  Collaborator,
  Delta,
  DocumentResponse,
  DocumentSummary,
  InviteAcceptResponse,
  InvitePreview,
  LoginRequest,
  PermissionRole,
  RecoveryReport,
  RegisterRequest,
  ShareResponse,
  SystemInfo,
  User,
  VersionDetail,
  VersionSummary,
} from './types';

const API_BASE = (import.meta.env.VITE_API_BASE_URL as string | undefined) ?? '/api';
const ACCESS_KEY = 'collab.accessToken';
const REFRESH_KEY = 'collab.refreshToken';

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly fields?: Record<string, string>;

  constructor(status: number, code: string, message: string, fields?: Record<string, string>) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.fields = fields;
  }
}

export function getAccessToken(): string | null {
  return localStorage.getItem(ACCESS_KEY);
}

export function getRefreshToken(): string | null {
  return localStorage.getItem(REFRESH_KEY);
}

export function storeTokens(tokens: Pick<AuthResponse, 'accessToken' | 'refreshToken'>): void {
  localStorage.setItem(ACCESS_KEY, tokens.accessToken);
  localStorage.setItem(REFRESH_KEY, tokens.refreshToken);
}

export function clearTokens(): void {
  localStorage.removeItem(ACCESS_KEY);
  localStorage.removeItem(REFRESH_KEY);
}

let refreshInFlight: Promise<boolean> | null = null;

async function refreshTokens(): Promise<boolean> {
  const refreshToken = getRefreshToken();
  if (!refreshToken) {
    return false;
  }
  if (!refreshInFlight) {
    refreshInFlight = (async () => {
      try {
        const response = await fetch(`${API_BASE}/auth/refresh`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ refreshToken }),
        });
        if (!response.ok) {
          return false;
        }
        const auth = (await response.json()) as AuthResponse;
        storeTokens(auth);
        return true;
      } catch {
        return false;
      } finally {
        refreshInFlight = null;
      }
    })();
  }
  return refreshInFlight;
}

async function request<T>(path: string, init: RequestInit = {}, retry = true): Promise<T> {
  const headers = new Headers(init.headers);
  if (init.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }
  const token = getAccessToken();
  if (token) {
    headers.set('Authorization', `Bearer ${token}`);
  }

  let response: Response;
  try {
    response = await fetch(`${API_BASE}${path}`, { ...init, headers });
  } catch {
    throw new ApiError(0, 'NETWORK_ERROR', 'Cannot reach the server. Check your connection.');
  }

  if (response.status === 401 && retry) {
    const refreshed = await refreshTokens();
    if (refreshed) {
      return request<T>(path, init, false);
    }
    clearTokens();
    window.dispatchEvent(new CustomEvent('collab:logout'));
  }

  if (!response.ok) {
    let body: ApiErrorBody | null = null;
    try {
      body = (await response.json()) as ApiErrorBody;
    } catch {
      // Non-JSON error response.
    }
    throw new ApiError(
      response.status,
      body?.code ?? `HTTP_${response.status}`,
      body?.message ?? response.statusText ?? 'Request failed',
      body?.fields,
    );
  }

  if (response.status === 204) {
    return undefined as T;
  }
  return (await response.json()) as T;
}

export const api = {
  auth: {
    register(body: RegisterRequest): Promise<AuthResponse> {
      return request('/auth/register', { method: 'POST', body: JSON.stringify(body) });
    },
    login(body: LoginRequest): Promise<AuthResponse> {
      return request('/auth/login', { method: 'POST', body: JSON.stringify(body) });
    },
    me(): Promise<User> {
      return request('/auth/me');
    },
    async logout(): Promise<void> {
      const refreshToken = getRefreshToken();
      if (refreshToken) {
        try {
          await request('/auth/logout', {
            method: 'POST',
            body: JSON.stringify({ refreshToken }),
          });
        } catch {
          // Logging out locally is still correct if the server is unreachable.
        }
      }
      clearTokens();
    },
  },

  documents: {
    list(query?: string): Promise<DocumentSummary[]> {
      const suffix = query && query.trim() ? `?q=${encodeURIComponent(query.trim())}` : '';
      return request(`/documents${suffix}`);
    },
    create(body: { title?: string; content?: Delta }): Promise<DocumentResponse> {
      return request('/documents', { method: 'POST', body: JSON.stringify(body) });
    },
    get(documentId: string): Promise<DocumentResponse> {
      return request(`/documents/${documentId}`);
    },
    update(
      documentId: string,
      body: { title?: string; content?: Delta },
    ): Promise<DocumentResponse> {
      return request(`/documents/${documentId}`, {
        method: 'PUT',
        body: JSON.stringify(body),
      });
    },
    delete(documentId: string): Promise<void> {
      return request(`/documents/${documentId}`, { method: 'DELETE' });
    },
  },

  sharing: {
    share(
      documentId: string,
      body: { email: string; role: PermissionRole; expiresInHours?: number },
    ): Promise<ShareResponse> {
      return request(`/documents/${documentId}/share`, {
        method: 'POST',
        body: JSON.stringify(body),
      });
    },
    collaborators(documentId: string): Promise<Collaborator[]> {
      return request(`/documents/${documentId}/collaborators`);
    },
    remove(documentId: string, userId: string): Promise<void> {
      return request(`/documents/${documentId}/collaborators/${userId}`, {
        method: 'DELETE',
      });
    },
    previewInvite(token: string): Promise<InvitePreview> {
      return request(`/invites/${encodeURIComponent(token)}`);
    },
    acceptInvite(token: string): Promise<InviteAcceptResponse> {
      return request(`/invites/${encodeURIComponent(token)}/accept`, { method: 'POST' });
    },
  },

  versions: {
    list(documentId: string): Promise<VersionSummary[]> {
      return request(`/documents/${documentId}/versions`);
    },
    get(documentId: string, versionId: string): Promise<VersionDetail> {
      return request(`/documents/${documentId}/versions/${versionId}`);
    },
    restore(documentId: string, versionId: string): Promise<DocumentResponse> {
      return request(`/documents/${documentId}/versions/${versionId}/restore`, {
        method: 'POST',
      });
    },
    createCheckpoint(documentId: string, label: string): Promise<VersionSummary> {
      return request(`/documents/${documentId}/versions`, {
        method: 'POST',
        body: JSON.stringify({ label }),
      });
    },
  },

  recovery: {
    preview(documentId: string): Promise<RecoveryReport> {
      return request(`/documents/${documentId}/recovery`);
    },
    repair(documentId: string): Promise<RecoveryReport> {
      return request(`/documents/${documentId}/recovery`, { method: 'POST' });
    },
  },

  system: {
    info(): Promise<SystemInfo> {
      return request('/system/info');
    },
  },
};
