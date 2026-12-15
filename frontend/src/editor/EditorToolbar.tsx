// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { ActionIcon, Button, Group, Popover, TextInput, Tooltip } from "@mantine/core";
import type { Editor } from "@tiptap/core";
import { useEditorState } from "@tiptap/react";
import { forwardRef, useState, type FormEvent, type ReactNode } from "react";

import { LINK_HREF_PATTERN } from "./contract";

interface EditorToolbarProps {
  editor: Editor | null;
  disabled?: boolean;
  readOnly?: boolean;
}

interface ToolbarButtonProps {
  active?: boolean;
  children: ReactNode;
  disabled?: boolean;
  label: string;
  onClick: () => void;
}

const ToolbarButton = forwardRef<HTMLButtonElement, ToolbarButtonProps>(function ToolbarButton(
  { active = false, children, disabled, label, onClick },
  ref,
) {
  return (
    <Tooltip label={label}>
      <ActionIcon
        ref={ref}
        type="button"
        variant={active ? "filled" : "default"}
        size="sm"
        aria-label={label}
        aria-pressed={active}
        disabled={disabled}
        onMouseDown={(event) => event.preventDefault()}
        onClick={onClick}
      >
        {children}
      </ActionIcon>
    </Tooltip>
  );
});

type ButtonDefinition = {
  label: string;
  text: string;
  active?: (editor: Editor) => boolean;
  can: (editor: Editor) => boolean;
  run: (editor: Editor) => boolean;
};

const inlineButtons: ButtonDefinition[] = [
  {
    label: "Жирный",
    text: "B",
    active: (editor) => editor.isActive("bold"),
    can: (editor) => editor.can().toggleBold(),
    run: (editor) => editor.chain().focus().toggleBold().run(),
  },
  {
    label: "Курсив",
    text: "I",
    active: (editor) => editor.isActive("italic"),
    can: (editor) => editor.can().toggleItalic(),
    run: (editor) => editor.chain().focus().toggleItalic().run(),
  },
  {
    label: "Код",
    text: "</>",
    active: (editor) => editor.isActive("code"),
    can: (editor) => editor.can().toggleCode(),
    run: (editor) => editor.chain().focus().toggleCode().run(),
  },
  {
    label: "Зачёркнутый",
    text: "S",
    active: (editor) => editor.isActive("strike"),
    can: (editor) => editor.can().toggleStrike(),
    run: (editor) => editor.chain().focus().toggleStrike().run(),
  },
  {
    label: "Нижний индекс",
    text: "x₂",
    active: (editor) => editor.isActive("subscript"),
    can: (editor) => editor.can().toggleSubscript(),
    run: (editor) => editor.chain().focus().toggleSubscript().run(),
  },
  {
    label: "Верхний индекс",
    text: "x²",
    active: (editor) => editor.isActive("superscript"),
    can: (editor) => editor.can().toggleSuperscript(),
    run: (editor) => editor.chain().focus().toggleSuperscript().run(),
  },
];

const headingButtons: ButtonDefinition[] = ([1, 2, 3, 4] as const).map((level) => ({
  label: `Заголовок ${level}`,
  text: `H${level}`,
  active: (editor) => editor.isActive("heading", { level }),
  can: (editor) => editor.can().toggleHeading({ level }),
  run: (editor) => editor.chain().focus().toggleHeading({ level }).run(),
}));

const blockButtons: ButtonDefinition[] = [
  ...headingButtons,
  {
    label: "Маркированный список",
    text: "•",
    active: (editor) => editor.isActive("bulletList"),
    can: (editor) => editor.can().toggleBulletList(),
    run: (editor) => editor.chain().focus().toggleBulletList().run(),
  },
  {
    label: "Нумерованный список",
    text: "1.",
    active: (editor) => editor.isActive("orderedList"),
    can: (editor) => editor.can().toggleOrderedList(),
    run: (editor) => editor.chain().focus().toggleOrderedList().run(),
  },
  {
    label: "Цитата",
    text: ">",
    active: (editor) => editor.isActive("blockquote"),
    can: (editor) => editor.can().toggleBlockquote(),
    run: (editor) => editor.chain().focus().toggleBlockquote().run(),
  },
  {
    label: "Блок кода",
    text: "{ }",
    active: (editor) => editor.isActive("codeBlock"),
    can: (editor) => editor.can().toggleCodeBlock(),
    run: (editor) => editor.chain().focus().toggleCodeBlock().run(),
  },
  {
    label: "Горизонтальная линия",
    text: "―",
    active: (editor) => editor.isActive("horizontalRule"),
    can: (editor) => editor.can().setHorizontalRule(),
    run: (editor) => editor.chain().focus().setHorizontalRule().run(),
  },
];

const historyButtons: ButtonDefinition[] = [
  {
    label: "Отменить",
    text: "↶",
    can: (editor) => editor.can().undo(),
    run: (editor) => editor.chain().focus().undo().run(),
  },
  {
    label: "Повторить",
    text: "↷",
    can: (editor) => editor.can().redo(),
    run: (editor) => editor.chain().focus().redo().run(),
  },
];

export function EditorToolbar({ editor, disabled = false, readOnly = false }: EditorToolbarProps) {
  useEditorState({ editor, selector: ({ transactionNumber }) => transactionNumber });
  const [linkOpened, setLinkOpened] = useState(false);
  const [href, setHref] = useState("");
  const [linkError, setLinkError] = useState<string | null>(null);
  const notEditable = disabled || readOnly || !editor?.isEditable;

  const renderButtons = (definitions: ButtonDefinition[]) =>
    definitions.map((definition) => (
      <ToolbarButton
        key={definition.label}
        label={definition.label}
        active={editor ? definition.active?.(editor) : false}
        disabled={notEditable || !editor || !definition.can(editor)}
        onClick={() => {
          if (editor) definition.run(editor);
        }}
      >
        {definition.text}
      </ToolbarButton>
    ));

  const openLink = () => {
    if (!editor || notEditable) return;
    const currentHref = editor.getAttributes("link").href;
    setHref(typeof currentHref === "string" ? currentHref : "");
    setLinkError(null);
    setLinkOpened(true);
  };

  const submitLink = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!editor || notEditable) return;
    const value = href.trim();
    if (value && !LINK_HREF_PATTERN.test(value)) {
      setLinkError("Только ссылки http, https или mailto");
      return;
    }
    const chain = editor.chain().focus().extendMarkRange("link");
    if (value) chain.setLink({ href: value }).run();
    else chain.unsetLink().run();
    setLinkError(null);
    setLinkOpened(false);
  };

  const canSetLink =
    editor !== null && !notEditable && editor.can().setLink({ href: "https://example.com" });

  return (
    <Group gap={4} wrap="wrap" role="toolbar" aria-label="Форматирование">
      {renderButtons(inlineButtons)}
      <Popover
        opened={linkOpened}
        onChange={(opened) => {
          setLinkOpened(opened);
          if (!opened) setLinkError(null);
        }}
        disabled={notEditable}
        hideDetached={false}
        position="bottom-start"
        width={280}
        withArrow
      >
        <Popover.Target>
          <ToolbarButton
            label="Ссылка"
            active={editor?.isActive("link") ?? false}
            disabled={!canSetLink}
            onClick={() => {
              if (linkOpened) setLinkOpened(false);
              else openLink();
            }}
          >
            ↗
          </ToolbarButton>
        </Popover.Target>
        <Popover.Dropdown>
          <form onSubmit={submitLink}>
            <TextInput
              autoFocus
              label="Адрес ссылки"
              placeholder="https://example.com"
              value={href}
              error={linkError}
              onChange={(event) => {
                setHref(event.currentTarget.value);
                setLinkError(null);
              }}
            />
            <Group justify="flex-end" mt="sm">
              <Button type="submit" size="xs">
                Применить
              </Button>
            </Group>
          </form>
        </Popover.Dropdown>
      </Popover>
      {renderButtons(blockButtons)}
      {renderButtons(historyButtons)}
    </Group>
  );
}
