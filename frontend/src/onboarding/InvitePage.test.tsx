// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { App } from "../App";
import { AuthProvider } from "../auth/AuthProvider";
import * as oauth from "../auth/oauth";
import { resetRedirectImpl, setRedirectImpl } from "../auth/oauth";
import { clearTokens, setTokens } from "../auth/tokenStore";
import { INVITE_LOGIN_HINT_KEY } from "./inviteApi";
import { InvitePage } from "./InvitePage";
import { OnboardingPage } from "./OnboardingPage";

vi.mock("../auth/useMe", () => ({
  useMe: (enabled = true) => ({
    isPending: false,
    data: enabled
      ? {
          id: "u1",
          username: "alice",
          firstName: "Alice",
          lastName: "Author",
          memberships: [
            {
              id: "m1",
              role: "editor",
              active: true,
              office: { id: "o1", name: "Main", workMode: "SOLO" },
            },
          ],
          onboarding: { state: "PENDING" },
        }
      : undefined,
  }),
}));

vi.mock("../auth/usePatchOnboarding", () => ({
  usePatchOnboarding: () => ({
    mutateAsync: vi.fn().mockResolvedValue({}),
    isPending: false,
  }),
}));

vi.mock("../events/useLiveEvents", () => ({
  useLiveEvents: () => "open" as const,
}));

type FetchHandler = (request: Request) => Response | Promise<Response>;

function requestUrl(input: RequestInfo | URL): string {
  if (typeof input === "string") {
    return input;
  }
  if (input instanceof URL) {
    return input.href;
  }
  return input.url;
}

function requestMethod(input: RequestInfo | URL, init?: RequestInit): string {
  if (init?.method) {
    return init.method;
  }
  if (input instanceof Request) {
    return input.method;
  }
  return "GET";
}

function asRequest(input: RequestInfo | URL, init?: RequestInit): Request {
  if (input instanceof Request) {
    return input;
  }
  return new Request(input, init);
}

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function problemResponse(status: number, detail?: string): Response {
  return jsonResponse({ type: "about:blank", title: "Error", status, detail }, status);
}

function createRoutingFetch(
  handlers: {
    inviteGet?: FetchHandler;
    inviteAccept?: FetchHandler;
    default?: FetchHandler;
  },
): ReturnType<typeof vi.fn> {
  return vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const request = asRequest(input, init);
    const url = requestUrl(input);
    const method = requestMethod(input, init);

    if (method === "GET" && url.includes("/api/v1/invites/") && !url.includes("/accept")) {
      return handlers.inviteGet?.(request) ?? problemResponse(404);
    }
    if (method === "POST" && url.includes("/api/v1/invites/") && url.endsWith("/accept")) {
      return handlers.inviteAccept?.(request) ?? problemResponse(404);
    }
    return handlers.default?.(request) ?? new Response(null, { status: 404 });
  });
}

function renderInvite(path = "/invite/test-token") {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={[path]}>
          <AuthProvider>
            <Routes>
              <Route path="/invite/:token" element={<InvitePage />} />
            </Routes>
          </AuthProvider>
        </MemoryRouter>
      </QueryClientProvider>
    </MantineProvider>,
  );
}

function renderAppAt(path: string) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={[path]}>
          <App />
        </MemoryRouter>
      </QueryClientProvider>
    </MantineProvider>,
  );
}

beforeEach(() => {
  vi.spyOn(oauth, "startLogin").mockResolvedValue(undefined);
  setRedirectImpl(vi.fn());
});

afterEach(() => {
  vi.unstubAllGlobals();
  clearTokens();
  sessionStorage.clear();
  resetRedirectImpl();
  vi.restoreAllMocks();
});

describe("InvitePage", () => {
  it("renders valid invite without starting OAuth on mount", async () => {
    const fetchMock = createRoutingFetch({
      inviteGet: () => jsonResponse({ status: "VALID" }),
    });
    vi.stubGlobal("fetch", fetchMock);

    renderInvite();

    expect(await screen.findByRole("heading", { name: "Вас пригласили в Editorial Lab" })).toBeInTheDocument();
    expect(screen.queryByText("Переходим на страницу входа…")).not.toBeInTheDocument();
    expect(oauth.startLogin).not.toHaveBeenCalled();
  });

  it("sends GET invite status without Authorization header", async () => {
    const fetchMock = createRoutingFetch({
      inviteGet: (request) => {
        expect(request.headers.get("Authorization")).toBeNull();
        return jsonResponse({ status: "VALID" });
      },
    });
    vi.stubGlobal("fetch", fetchMock);

    renderInvite();

    await screen.findByRole("heading", { name: "Вас пригласили в Editorial Lab" });
    const inviteGets = fetchMock.mock.calls.filter(([input, init]) => {
      const method = requestMethod(input, init);
      const url = requestUrl(input);
      return method === "GET" && url.includes("/api/v1/invites/");
    });
    expect(inviteGets.length).toBeGreaterThanOrEqual(1);
  });

  it.each([
    ["EXPIRED", "Срок действия истёк"],
    ["EXHAUSTED", "Приглашение уже использовано"],
    ["DISABLED", "Приглашение отключено"],
    ["NOT_FOUND", "Приглашение не найдено"],
  ] as const)("shows invalid invite for preview status %s", async (status, reason) => {
    const fetchMock = createRoutingFetch({
      inviteGet: () => jsonResponse({ status }),
    });
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup();

    renderInvite();

    expect(
      await screen.findByRole("heading", { name: "Ссылка-приглашение недействительна" }),
    ).toBeInTheDocument();
    expect(screen.getByText(reason)).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Войти" }));
    expect(oauth.startLogin).toHaveBeenCalledWith("/");
  });

  it("shows validation errors and does not POST when fields are invalid", async () => {
    const fetchMock = createRoutingFetch({
      inviteGet: () => jsonResponse({ status: "VALID" }),
      inviteAccept: () => problemResponse(400, "should not run"),
    });
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup();

    renderInvite();
    await screen.findByRole("heading", { name: "Вас пригласили в Editorial Lab" });

    await user.click(screen.getByRole("button", { name: "Начать" }));
    expect(await screen.findByText("Укажите имя")).toBeInTheDocument();
    expect(screen.getByText("Укажите корректный email")).toBeInTheDocument();
    expect(screen.getByText("Пароль должен быть не короче 10 символов")).toBeInTheDocument();

    await user.type(screen.getByLabelText("Имя"), "Anna");
    await user.type(screen.getByLabelText("Email"), "bad");
    await user.type(screen.getByLabelText("Пароль"), "123456789");
    await user.click(screen.getByRole("button", { name: "Начать" }));

    expect(await screen.findByText("Укажите корректный email")).toBeInTheDocument();
    expect(screen.getByText("Пароль должен быть не короче 10 символов")).toBeInTheDocument();

    const acceptCalls = fetchMock.mock.calls.filter(([input, init]) => {
      const method = requestMethod(input, init);
      const url = requestUrl(input);
      return method === "POST" && url.includes("/accept");
    });
    expect(acceptCalls).toHaveLength(0);
  });

  it("accepts invite, stores login hint without password, and starts OAuth to onboarding", async () => {
    let acceptBody: unknown;
    const fetchMock = createRoutingFetch({
      inviteGet: () => jsonResponse({ status: "VALID" }),
      inviteAccept: async (request) => {
        expect(request.headers.get("Authorization")).toBeNull();
        acceptBody = await request.json();
        return jsonResponse({ username: "anna@example.com", loginHint: "anna@example.com" }, 201);
      },
    });
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup();

    renderInvite();
    await screen.findByRole("heading", { name: "Вас пригласили в Editorial Lab" });

    await user.type(screen.getByLabelText("Имя"), "  Anna  ");
    await user.type(screen.getByLabelText("Email"), " anna@example.com ");
    await user.type(screen.getByLabelText("Пароль"), "password-10");
    await user.click(screen.getByRole("button", { name: "Начать" }));

    await screen.findByText(
      "Аккаунт создан. Переходим на страницу входа — введите ваш email и пароль…",
    );
    expect(acceptBody).toEqual({
      name: "Anna",
      email: "anna@example.com",
      password: "password-10",
    });
    const stored = JSON.parse(String(sessionStorage.getItem(INVITE_LOGIN_HINT_KEY)));
    expect(stored).toEqual({ username: "anna@example.com", loginHint: "anna@example.com" });
    expect(stored).not.toHaveProperty("password");
    expect(oauth.startLogin).toHaveBeenCalledWith("/onboarding");
  });

  it("shows 400 problem detail", async () => {
    const fetchMock = createRoutingFetch({
      inviteGet: () => jsonResponse({ status: "VALID" }),
      inviteAccept: () => problemResponse(400, "Email format invalid"),
    });
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup();

    renderInvite();
    await screen.findByRole("heading", { name: "Вас пригласили в Editorial Lab" });
    await user.type(screen.getByLabelText("Имя"), "Anna");
    await user.type(screen.getByLabelText("Email"), "anna@example.com");
    await user.type(screen.getByLabelText("Пароль"), "password-10");
    await user.click(screen.getByRole("button", { name: "Начать" }));
    expect(await screen.findByText("Email format invalid")).toBeInTheDocument();
  });

  it("shows generic message on 400 without detail", async () => {
    const fetchMock = createRoutingFetch({
      inviteGet: () => jsonResponse({ status: "VALID" }),
      inviteAccept: () => problemResponse(400),
    });
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup();

    renderInvite();
    await screen.findByRole("heading", { name: "Вас пригласили в Editorial Lab" });
    await user.type(screen.getByLabelText("Имя"), "Anna");
    await user.type(screen.getByLabelText("Email"), "anna@example.com");
    await user.type(screen.getByLabelText("Пароль"), "password-10");
    await user.click(screen.getByRole("button", { name: "Начать" }));
    expect(await screen.findByText("Проверьте введённые данные")).toBeInTheDocument();
  });

  it("shows 409 message and login button", async () => {
    const fetchMock = createRoutingFetch({
      inviteGet: () => jsonResponse({ status: "VALID" }),
      inviteAccept: () => problemResponse(409, "Conflict"),
    });
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup();

    renderInvite();
    await screen.findByRole("heading", { name: "Вас пригласили в Editorial Lab" });
    await user.type(screen.getByLabelText("Имя"), "Anna");
    await user.type(screen.getByLabelText("Email"), "anna@example.com");
    await user.type(screen.getByLabelText("Пароль"), "password-10");
    await user.click(screen.getByRole("button", { name: "Начать" }));

    expect(
      await screen.findByText("Этот email уже зарегистрирован. Войдите или используйте другой email."),
    ).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Войти" }));
    expect(oauth.startLogin).toHaveBeenCalledWith("/");
  });

  it("refetches status after 410 and shows invalid invite view", async () => {
    let acceptCalls = 0;
    let getCalls = 0;
    const fetchMock = createRoutingFetch({
      inviteGet: (request) => {
        expect(request.headers.get("Authorization")).toBeNull();
        getCalls += 1;
        if (getCalls === 1) {
          return jsonResponse({ status: "VALID" });
        }
        return jsonResponse({ status: "EXHAUSTED" });
      },
      inviteAccept: () => {
        acceptCalls += 1;
        return problemResponse(410);
      },
    });
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup();

    renderInvite();
    await screen.findByRole("heading", { name: "Вас пригласили в Editorial Lab" });
    await user.type(screen.getByLabelText("Имя"), "Anna");
    await user.type(screen.getByLabelText("Email"), "anna@example.com");
    await user.type(screen.getByLabelText("Пароль"), "password-10");
    await user.click(screen.getByRole("button", { name: "Начать" }));

    expect(
      await screen.findByRole("heading", { name: "Ссылка-приглашение недействительна" }),
    ).toBeInTheDocument();
    expect(screen.getByText("Приглашение уже использовано")).toBeInTheDocument();
    expect(acceptCalls).toBe(1);
    expect(getCalls).toBeGreaterThanOrEqual(2);
  });

  it("shows 429 rate limit message", async () => {
    const fetchMock = createRoutingFetch({
      inviteGet: () => jsonResponse({ status: "VALID" }),
      inviteAccept: () => problemResponse(429, "Too many"),
    });
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup();

    renderInvite();
    await screen.findByRole("heading", { name: "Вас пригласили в Editorial Lab" });
    await user.type(screen.getByLabelText("Имя"), "Anna");
    await user.type(screen.getByLabelText("Email"), "anna@example.com");
    await user.type(screen.getByLabelText("Пароль"), "password-10");
    await user.click(screen.getByRole("button", { name: "Начать" }));

    expect(await screen.findByText("Слишком много попыток. Попробуйте позже.")).toBeInTheDocument();
  });

  it("keeps form usable after 500 and network error on accept", async () => {
    let acceptAttempts = 0;
    const fetchMock = createRoutingFetch({
      inviteGet: () => jsonResponse({ status: "VALID" }),
      inviteAccept: () => {
        acceptAttempts += 1;
        if (acceptAttempts === 1) {
          return problemResponse(500);
        }
        throw new TypeError("network failed");
      },
    });
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup();

    renderInvite();
    await screen.findByRole("heading", { name: "Вас пригласили в Editorial Lab" });
    await user.type(screen.getByLabelText("Имя"), "Anna");
    await user.type(screen.getByLabelText("Email"), "anna@example.com");
    await user.type(screen.getByLabelText("Пароль"), "password-10");

    await user.click(screen.getByRole("button", { name: "Начать" }));
    expect(
      await screen.findByText("Не удалось завершить регистрацию. Попробуйте ещё раз."),
    ).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Начать" })).toBeEnabled();

    await user.click(screen.getByRole("button", { name: "Начать" }));
    expect(
      await screen.findByText("Не удалось завершить регистрацию. Попробуйте ещё раз."),
    ).toBeInTheDocument();
  });

  it("shows preview retry on GET network failure", async () => {
    let getAttempts = 0;
    const fetchMock = createRoutingFetch({
      inviteGet: () => {
        getAttempts += 1;
        if (getAttempts === 1) {
          throw new TypeError("offline");
        }
        return jsonResponse({ status: "VALID" });
      },
    });
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup();

    renderInvite();
    expect(await screen.findByRole("button", { name: "Повторить" })).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Повторить" }));
    expect(await screen.findByRole("heading", { name: "Вас пригласили в Editorial Lab" })).toBeInTheDocument();
  });

  it("shows signed-in message for authenticated users without calling invite GET", async () => {
    setTokens({ accessToken: "at", refreshToken: "rt", expiresAt: Date.now() + 60_000 });
    const fetchMock = vi.fn(async (_input: RequestInfo | URL, _init?: RequestInit) =>
      new Response(null, { status: 404 }),
    );
    vi.stubGlobal("fetch", fetchMock);

    renderInvite();

    expect(await screen.findByText("Вы уже вошли как Alice Author")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Перейти в приложение" })).toHaveAttribute("href", "/");
    const inviteGets = fetchMock.mock.calls.filter(([input, init]) => {
      const url = requestUrl(input);
      const method = requestMethod(input, init);
      return method === "GET" && url.includes("/api/v1/invites/");
    });
    expect(inviteGets).toHaveLength(0);
  });

  it("shows onboarding placeholder when authenticated", async () => {
    setTokens({ accessToken: "at", refreshToken: "rt", expiresAt: Date.now() + 60_000 });
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = requestUrl(input);
        const method = requestMethod(input, init);
        if (method === "GET" && url.endsWith("/api/v1/me")) {
          return jsonResponse({
            id: "u1",
            username: "alice",
            firstName: "Alice",
            lastName: "Author",
            memberships: [],
            onboarding: { state: "PENDING" },
          });
        }
        if (method === "GET" && url.includes("/api/v1/actions")) {
          return jsonResponse([]);
        }
        return new Response(null, { status: 404 });
      }),
    );

    renderAppAt("/onboarding");

    expect(
      await screen.findByRole("heading", { name: "Добро пожаловать в Editorial Lab" }),
    ).toBeInTheDocument();
    expect(screen.getByText("Проверить свой текст")).toBeInTheDocument();
  });

  it("renders onboarding wizard component in isolation", () => {
    render(
      <MantineProvider>
        <MemoryRouter>
          <OnboardingPage />
        </MemoryRouter>
      </MantineProvider>,
    );
    expect(screen.getByRole("button", { name: "Пропустить" })).toBeInTheDocument();
  });

  it("switches to NOT_FOUND invalid view when accept returns 404", async () => {
    const fetchMock = createRoutingFetch({
      inviteGet: () => jsonResponse({ status: "VALID" }),
      inviteAccept: () => problemResponse(404),
    });
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup();

    renderInvite();
    await screen.findByRole("heading", { name: "Вас пригласили в Editorial Lab" });
    await user.type(screen.getByLabelText("Имя"), "Anna");
    await user.type(screen.getByLabelText("Email"), "anna@example.com");
    await user.type(screen.getByLabelText("Пароль"), "password-10");
    await user.click(screen.getByRole("button", { name: "Начать" }));

    expect(
      await screen.findByRole("heading", { name: "Ссылка-приглашение недействительна" }),
    ).toBeInTheDocument();
    expect(screen.getByText("Приглашение не найдено")).toBeInTheDocument();
  });
});