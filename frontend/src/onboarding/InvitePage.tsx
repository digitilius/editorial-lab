// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  Alert,
  Button,
  Center,
  Container,
  PasswordInput,
  Stack,
  Text,
  TextInput,
  Title,
} from "@mantine/core";
import { useCallback, useEffect, useState, type FormEvent } from "react";
import { Link, useParams } from "react-router-dom";

import { ApiError } from "../api/problem";
import { useAuth } from "../auth/AuthProvider";
import { useMe } from "../auth/useMe";
import {
  acceptInvite,
  getInviteStatus,
  saveInviteLoginHint,
  type AcceptInviteRequest,
  type InviteStatusResponse,
  type PublicInviteStatus,
} from "./inviteApi";

const INVALID_STATUS_MESSAGES: Record<Exclude<PublicInviteStatus, "VALID">, string> = {
  EXPIRED: "Срок действия истёк",
  EXHAUSTED: "Приглашение уже использовано",
  DISABLED: "Приглашение отключено",
  NOT_FOUND: "Приглашение не найдено",
};

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

function meDisplayName(me: {
  firstName?: string | null;
  lastName?: string | null;
  username?: string | null;
}): string {
  const parts = [me.firstName, me.lastName].filter((part): part is string => Boolean(part && part.trim()));
  if (parts.length > 0) {
    return parts.join(" ");
  }
  return me.username ?? "";
}

function isInvalidStatus(
  status: PublicInviteStatus,
): status is Exclude<PublicInviteStatus, "VALID"> {
  return status !== "VALID";
}

interface FieldErrors {
  name?: string;
  email?: string;
  password?: string;
}

function InvalidInviteView({ status, onLogin }: { status: PublicInviteStatus; onLogin: () => void }) {
  const reason = isInvalidStatus(status)
    ? INVALID_STATUS_MESSAGES[status]
    : "Приглашение больше недоступно";

  return (
    <Stack gap="md" maw={480}>
      <Title order={2}>Ссылка-приглашение недействительна</Title>
      <Text>{reason}</Text>
      <Text c="dimmed">Если вы уже регистрировались, войдите</Text>
      <Button onClick={onLogin}>Войти</Button>
    </Stack>
  );
}

export function InvitePage() {
  const { token } = useParams<{ token: string }>();
  const { status, login } = useAuth();
  const { data: me, isPending: mePending } = useMe(status === "authenticated");

  const [previewLoading, setPreviewLoading] = useState(
    () => status === "anonymous" && Boolean(token),
  );
  const [previewError, setPreviewError] = useState(false);
  const [preview, setPreview] = useState<InviteStatusResponse | null>(null);
  const [previewRetryNonce, setPreviewRetryNonce] = useState(0);

  const [name, setName] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [accountCreated, setAccountCreated] = useState(false);

  useEffect(() => {
    if (status === "authenticated" || !token) {
      return;
    }
    let cancelled = false;
    void (async () => {
      try {
        const data = await getInviteStatus(token);
        if (cancelled) {
          return;
        }
        setPreview(data);
        setPreviewError(false);
      } catch (error) {
        if (cancelled) {
          return;
        }
        const httpStatus = error instanceof ApiError ? error.status : 0;
        if (httpStatus >= 500 || !(error instanceof ApiError)) {
          setPreviewError(true);
          setPreview(null);
        } else {
          setPreview({ status: "NOT_FOUND" });
        }
      } finally {
        if (!cancelled) {
          setPreviewLoading(false);
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [status, token, previewRetryNonce]);

  const retryPreview = useCallback(() => {
    setPreviewLoading(true);
    setPreviewError(false);
    setPreview(null);
    setPreviewRetryNonce((value) => value + 1);
  }, []);

  const handleLogin = useCallback(() => {
    void login("/");
  }, [login]);

  const switchToInvalid = useCallback(
    async (fallback: PublicInviteStatus = "NOT_FOUND") => {
      if (!token) {
        setPreview({ status: fallback });
        return;
      }
      try {
        const data = await getInviteStatus(token);
        if (data.status === "VALID") {
          setPreview({ status: fallback });
        } else {
          setPreview(data);
        }
      } catch {
        setPreview({ status: fallback });
      }
    },
    [token],
  );

  const validateForm = useCallback((): AcceptInviteRequest | null => {
    const trimmedName = name.trim();
    const trimmedEmail = email.trim();
    const nextErrors: FieldErrors = {};

    if (!trimmedName) {
      nextErrors.name = "Укажите имя";
    } else if (trimmedName.length > 128) {
      nextErrors.name = "Имя не длиннее 128 символов";
    }
    if (!trimmedEmail) {
      nextErrors.email = "Укажите корректный email";
    } else if (!EMAIL_PATTERN.test(trimmedEmail)) {
      nextErrors.email = "Укажите корректный email";
    }
    if (!password) {
      nextErrors.password = "Пароль должен быть не короче 10 символов";
    } else if (password.length < 10) {
      nextErrors.password = "Пароль должен быть не короче 10 символов";
    } else if (password.length > 128) {
      nextErrors.password = "Пароль не длиннее 128 символов";
    }

    setFieldErrors(nextErrors);
    if (Object.keys(nextErrors).length > 0) {
      return null;
    }
    return { name: trimmedName, email: trimmedEmail, password };
  }, [email, name, password]);

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setFormError(null);
    const body = validateForm();
    if (!body || !token) {
      return;
    }
    setSubmitting(true);
    try {
      const result = await acceptInvite(token, body);
      saveInviteLoginHint(result);
      setAccountCreated(true);
      void login("/onboarding");
    } catch (error) {
      if (error instanceof ApiError) {
        if (error.status === 400) {
          setFormError(error.problem.detail ?? "Проверьте введённые данные");
        } else if (error.status === 409) {
          setFormError("Этот email уже зарегистрирован. Войдите или используйте другой email.");
        } else if (error.status === 410) {
          await switchToInvalid();
        } else if (error.status === 404) {
          setPreview({ status: "NOT_FOUND" });
        } else if (error.status === 429) {
          setFormError("Слишком много попыток. Попробуйте позже.");
        } else if (error.status >= 500) {
          setFormError("Не удалось завершить регистрацию. Попробуйте ещё раз.");
        } else {
          setFormError("Не удалось завершить регистрацию. Попробуйте ещё раз.");
        }
      } else {
        setFormError("Не удалось завершить регистрацию. Попробуйте ещё раз.");
      }
    } finally {
      setSubmitting(false);
    }
  };

  if (status === "authenticated") {
    const signedInLabel =
      me && !mePending
        ? `Вы уже вошли как ${meDisplayName(me)}`
        : "Вы уже вошли в систему";
    return (
      <Container size="sm" py="xl">
        <Stack gap="md" maw={480}>
          <Title order={2}>{signedInLabel}</Title>
          <Button component={Link} to="/">
            Перейти в приложение
          </Button>
        </Stack>
      </Container>
    );
  }

  if (!token) {
    return (
      <Container size="sm" py="xl">
        <InvalidInviteView status="NOT_FOUND" onLogin={handleLogin} />
      </Container>
    );
  }

  if (previewLoading && !preview && !previewError) {
    return (
      <Container size="sm" py="xl">
        <Center mih={160}>
          <Text c="dimmed">Загружаем приглашение…</Text>
        </Center>
      </Container>
    );
  }

  if (previewError) {
    return (
      <Container size="sm" py="xl">
        <Stack gap="md" maw={480}>
          <Text>Не удалось загрузить приглашение. Проверьте подключение к интернету и попробуйте снова.</Text>
          <Button onClick={retryPreview}>Повторить</Button>
        </Stack>
      </Container>
    );
  }

  if (preview && isInvalidStatus(preview.status)) {
    return (
      <Container size="sm" py="xl">
        <InvalidInviteView status={preview.status} onLogin={handleLogin} />
      </Container>
    );
  }

  if (accountCreated) {
    return (
      <Container size="sm" py="xl">
        <Stack gap="md" maw={480}>
          <Title order={3}>Аккаунт создан. Переходим на страницу входа — введите ваш email и пароль…</Title>
        </Stack>
      </Container>
    );
  }

  return (
    <Container size="sm" py="xl">
      <Stack gap="md" maw={480}>
        <Title order={2}>Вас пригласили в Editorial Lab</Title>
        <Text c="dimmed">
          После нажатия «Начать» откроется обычная страница входа: войдите с указанным email и паролем.
        </Text>
        <form noValidate onSubmit={(event) => void handleSubmit(event)}>
          <Stack gap="md">
            <TextInput
              label="Имя"
              value={name}
              onChange={(event) => setName(event.currentTarget.value)}
              error={fieldErrors.name}
              disabled={submitting}
              maxLength={128}
            />
            <TextInput
              label="Email"
              type="email"
              value={email}
              onChange={(event) => setEmail(event.currentTarget.value)}
              error={fieldErrors.email}
              disabled={submitting}
            />
            <PasswordInput
              label="Пароль"
              value={password}
              onChange={(event) => setPassword(event.currentTarget.value)}
              error={fieldErrors.password}
              disabled={submitting}
              maxLength={128}
            />
            {formError ? (
              <Alert color="red" variant="light">
                {formError}
                {formError.includes("зарегистрирован") ? (
                  <Button variant="subtle" size="compact-sm" mt="xs" onClick={handleLogin}>
                    Войти
                  </Button>
                ) : null}
              </Alert>
            ) : null}
            <Button type="submit" loading={submitting} disabled={submitting}>
              Начать
            </Button>
          </Stack>
        </form>
      </Stack>
    </Container>
  );
}