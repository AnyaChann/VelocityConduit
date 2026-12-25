# Message formats: Legacy, Raw, MiniMessage

In Weditor you need none of this to begin: the [text tools](editor#text-tools) write the tags for you.

VelocityConduit detects the format of every message template on its own. There is no global switch.

## The three formats

| Format | Detected when | Example |
|---|---|---|
| **MiniMessage** | the text contains a valid MiniMessage tag | `<gold>Welcome</gold>` |
| **Legacy** | no MiniMessage tag, but at least one valid `&` or `§` code | `&aWelcome` |
| **Raw** | neither is present; the text is shown literally | `Research & Development` |

Detection looks for real syntax only. Text such as `<3` or an unknown `<word>` stays Raw, and an `&` that is not followed by a valid code is not formatting.

## Rules

- Detection runs on the template **before** placeholders are filled in. Player names and command arguments are inserted as plain text, so they cannot inject colours or tags.
- One template must not mix Legacy codes and MiniMessage tags. Validation reports this before a draft can be applied.
- A placeholder inside `<gradient>` or `<rainbow>` is filled in, and the colours run over its value.
- An `&` in the address of a link is part of the address: `<click:open_url:'https://example.com/?a=1&b=2'>`. A placeholder in there is not filled in.
- The detected format is shown beside message fields in the editor and preview.

## Showing a marker literally

Put a backslash before the marker:

```
message: '\&a is the code for green'
broadcast: '\<gold> is a MiniMessage tag'
```

Inside a double-quoted YAML string the backslash itself must be doubled, for example `"\\&a"`. Text such as `R&D` is ambiguous because `&D` is a valid Legacy code; write `R\&D` to keep it literal.

## Upgrading from useLegacyColours

`settings.useLegacyColours` is deprecated. Existing files that contain it still load and print one warning at startup, but the value no longer changes how messages are parsed. New `config.yaml` files no longer include it. You can remove the key whenever convenient.
