# Test fixtures for import and export (step 1.6.9)

All files here are synthetic: they contain invented text and a generated 16x12 picture, no real documents.

- `report.docx` is built from `source/report.md` with Pandoc 3.14:
  `cd source && pandoc report.md -f markdown -t docx -o ../report.docx`
  (headings, nested lists, a table, two figures with captions, a quote, a code block, a footnote and a paragraph
  in the custom Word style `Sidebar`).
- Do not add real texts here: this repository is public.
