"""Conservative extraction of explicitly labelled product information.

No network calls, persistence, or inference of missing values.
Only unambiguous candidates with a per-100-g basis are returned.
Supports wrapped multilingual tables as well as explicit single-line labels.
"""
import re
import unicodedata

from app.schemas import LabelProductDraft

FLAGS = re.IGNORECASE
BASIS = r"(?:на|per|pro|pour|je)\s*100\s*(?:г|g)\b"
BASIS_HEADER = re.compile(
    rf"(?:харчова\s+цінність|поживна\s+цінність|питательная\s+ценность|пищевая\s+ценность|nutrition(?:al)?(?:\s+(?:facts|information|values|declaration))?|nährwert(?:e|angaben)?|valeurs\s+nutritionnelles)?\s*[:(]?\s*(?:{BASIS}|100\s*(?:г|g)\b)\s*[):]?", FLAGS
)
OTHER_BASIS = re.compile(
    r"(?:\b(?:порці\w*|порци\w*|serving\w*|portion\w*)\b|\b100\s*(?:мл|ml)\b|\b(?:на|per|pro|pour|je)\s*(?!100\s*(?:г|g)\b)\d+\s*(?:г|g|мл|ml)\b)", FLAGS
)
END_SECTION = re.compile(r"^(?:склад|состав|ingredients?|zutaten|ingrédients|виробник|производитель|manufacturer|зберігання|storage|назва|бренд|штрихкод)\b", FLAGS)
NUMBER = r"(\d{1,4}(?:[.,]\d{1,4})?)"
GRAM = r"(?:грам(?:ів|и|мов)?|grams?|г|g)"
KCAL = r"(?:ккал|kcal)"
KJ = r"(?:кдж|kj)"
SEP = r"\s*[:=–]?\s*"
LABELS = {
    "calories_per_100g": r"(?:енергетична\s+цінність|енергетична\s+вартість|энергетическая\s+ценность|калорійність|калорийность|калорії|calories|energy|energie|énergie|brennwert)",
    "protein_per_100g": r"(?:білки|білок|белки|белок|proteins?|eiweiß|eiweiss|protéines?)",
    "fat_per_100g": r"(?:жири|жир|жиры|fats?|fett|matières\s+grasses|lipides)",
    "carbs_per_100g": r"(?:вуглеводи|углеводы|carbohydrates?|carbs|kohlenhydrate|glucides)",
}
META = {
    "name": r"(?:назва(?:\s+продукту)?|название(?:\s+продукта)?|product\s+name|name|produktname|nom\s+du\s+produit)",
    "brand": r"(?:бренд|торгова\s+марка|brand|marke|marque)",
    "barcode": r"(?:штрих[ -]?код|barcode|ean(?:-13)?|gtin|upc(?:-a)?)",
}


def _valid_gtin(value: str) -> bool:
    if not re.fullmatch(r"(?:[0-9]{8}|[0-9]{12}|[0-9]{13}|[0-9]{14})", value):
        return False
    total = sum(int(digit) * (3 if index % 2 == 0 else 1)
                for index, digit in enumerate(reversed(value[:-1])))
    return (10 - total % 10) % 10 == int(value[-1])


# A table header may be split over several OCR lines. Require a nutrition
# heading near the standalone basis; do not treat arbitrary weights as headers.
TABLE_HEADING = re.compile(
    r"nutrition(?:al)?\s+(?:facts|information|values|declaration|dedaration)|"
    r"поживна\s+цінність|харчова\s+цінність|пищевая\s+ценность|"
    r"nährwert|nahrwert|valeurs\s+nutritionnelles|dichiarazione\s+nutrizionale",
    FLAGS,
)
TABLE_BASIS = re.compile(r"100\s*(?:g|г)(?:\s*[-–/]\s*[gгr])?\s*[:.]?", FLAGS)
# Recognize translations at the START of a row. Never search arbitrary
# ingredient sentences for nutrient words or choose the closest number.
TABLE_LABELS = {
    **LABELS,
    "calories_per_100g": rf"(?:{LABELS['calories_per_100g']}|energia|energi|energija|energijska\s+vrednost)",
    "fat_per_100g": rf"(?:{LABELS['fat_per_100g']}|grassi|grasas|gräsimi|masti|vetten|fed[t]?)",
    "carbs_per_100g": rf"(?:{LABELS['carbs_per_100g']}|carboidrati|hidratos\s+de\s+carbono|sacharidy|koolhydraten|glucide)",
    "protein_per_100g": rf"(?:{LABELS['protein_per_100g']}|proteine|proteinas|proteini|proteiner)",
    "ignored": r"(?:of\s+which|dont|davon|з\s+них|из\s+них|saturates|saturated\s+fat|sugars?|цукри|сахар|fibre|fiber|ballaststoffe|харчові\s+волокна|клітковина|salt|sale|salz|sel|сіль|соль|sodium)",
}
ROW_START = {key: re.compile(rf"^{label}\b", FLAGS) for key, label in TABLE_LABELS.items()}
# Narrowly scoped aliases for OCR's bilingual unit cells (g-г, g-F, gt).
TABLE_GRAM = r"(?:g|г|gr|gt|9-г|g[-–][гgf]|г[-–]g)"
GRAM_CELL = re.compile(rf"{TABLE_GRAM}", FLAGS)
KCAL_CELL = re.compile(rf"(?:{KCAL}|kcal[-–]ккал|[кk][сc][аa][їiіl][-–]ккал)", FLAGS)
KJ_CELL = re.compile(rf"(?:{KJ}|kj[-–]кдж)", FLAGS)
VALUE_CELL = re.compile(rf"{NUMBER}", FLAGS)


def _table_header(rows: list[str], index: int) -> bool:
    row = rows[index]
    if OTHER_BASIS.search(row):
        return False
    if BASIS_HEADER.fullmatch(row) and not TABLE_BASIS.fullmatch(row):
        return True
    recent = rows[max(0, index - 5):index]
    return bool(TABLE_BASIS.fullmatch(row)
                and any(TABLE_HEADING.search(previous) for previous in recent)
                and not any(OTHER_BASIS.search(previous) for previous in recent))


def _row_key(row: str) -> str | None:
    # Subrows must be boundaries, not candidates for total fat/carbs.
    if ROW_START["ignored"].search(row):
        return "ignored"
    return next((key for key, pattern in ROW_START.items()
                 if key != "ignored" and pattern.search(row)), None)


def _wrapped_value(key: str, block: list[str], allow_bare: bool) -> float | None:
    """Read one bounded nutrient block; refuse multi-column or mixed-unit rows."""
    # A row of translations can also carry its value on the same line.
    # Require multiple recognized translations, a unit, and no competing label.
    if len(block) == 1:
        unit = KCAL if key == "calories_per_100g" else GRAM
        match = re.fullmatch(rf"([^\d]+?){NUMBER}\s*{unit}", block[0], FLAGS)
        if not match:
            return None
        prefix, number = match.groups()
        if re.search(r"[-−]\s*$", prefix) or len(re.findall(rf"\b{TABLE_LABELS[key]}\b", prefix, FLAGS)) < 2:
            return None
        if any(re.search(rf"\b{label}\b", prefix, FLAGS)
               for other, label in TABLE_LABELS.items() if other != key):
            return None
        value = float(number.replace(",", "."))
        return value if 0 <= value <= (900 if key == "calories_per_100g" else 100) else None
    # For kcal, an explicit kcal unit is mandatory; never convert or guess kJ.
    if key == "calories_per_100g":
        hits = []
        for i, line in enumerate(block):
            pair = re.fullmatch(rf"{NUMBER}\s*{KCAL}", line, FLAGS)
            if pair:
                hits.append((i, float(pair.group(1).replace(",", "."))))
            elif KCAL_CELL.fullmatch(line) and i + 1 < len(block):
                number = VALUE_CELL.fullmatch(block[i + 1])
                if number:
                    hits.append((i + 1, float(number.group(1).replace(",", "."))))
        if len(hits) != 1:
            return None
        i, value = hits[0]
        # Reject another numeric cell following the kcal result (e.g. portion).
        if any(re.search(r"\d", line) for line in block[i + 1:]):
            return None
        return value if 0 <= value <= 900 else None

    numeric = []
    for i, line in enumerate(block):
        # Inline values are handled by the original strict parser. In wrapped
        # blocks, accept only isolated number/unit cells, never embedded digits.
        match = re.fullmatch(rf"{NUMBER}\s*(?:{TABLE_GRAM})?", line, FLAGS)
        if match:
            explicit_unit = bool(re.fullmatch(rf"{NUMBER}\s*{TABLE_GRAM}", line, FLAGS))
            explicit_unit |= i > 0 and bool(GRAM_CELL.fullmatch(block[i - 1]))
            explicit_unit |= i + 1 < len(block) and bool(GRAM_CELL.fullmatch(block[i + 1]))
            if not (explicit_unit or allow_bare):
                return None
            numeric.append(float(match.group(1).replace(",", ".")))
        elif re.search(r"\d", line):
            # Unit aliases containing a misread g are allowed, not stray numbers.
            if not GRAM_CELL.fullmatch(line):
                return None
    if len(numeric) != 1 or not 0 <= numeric[0] <= 100:
        return None
    return numeric[0]


def _wrapped_candidates(rows: list[str], candidates: dict[str, set]) -> None:
    active = False
    allow_bare = False
    key = None
    block: list[str] = []

    def flush():
        if key in LABELS and block:
            value = _wrapped_value(key, block, allow_bare)
            if value is not None:
                candidates[key].add(value)

    for i, row in enumerate(rows):
        if not row:
            continue
        if OTHER_BASIS.search(row) or END_SECTION.search(row):
            flush()
            active, key, block = False, None, []
            continue
        if _table_header(rows, i):
            flush()
            active, key, block = True, None, []
            # Only explicit single-column table headers permit a bare value.
            allow_bare = bool(TABLE_BASIS.fullmatch(row))
            continue
        if not active:
            continue
        next_key = _row_key(row)
        if next_key is not None:
            # Repeated translations of the same label before its value belong
            # together. After a numeric value, kcal may follow the kJ cell.
            energy_continuation = key == next_key == "calories_per_100g" and not any(KCAL_CELL.fullmatch(x) for x in block)
            before_value = not any(re.search(r"\d", x) and not GRAM_CELL.fullmatch(x) for x in block)
            if key == next_key and (before_value or energy_continuation):
                block.append(row)
            else:
                flush()
                key, block = next_key, [row]
            continue
        if key not in LABELS:
            continue
        # Only known unit/value cells can follow a recognized nutrient row.
        if (VALUE_CELL.fullmatch(row) or GRAM_CELL.fullmatch(row)
                or KCAL_CELL.fullmatch(row) or KJ_CELL.fullmatch(row)
                or re.fullmatch(rf"{NUMBER}\s*(?:{TABLE_GRAM}|{KCAL}|{KJ})", row, FLAGS)):
            block.append(row)
        else:
            flush()
            key, block = None, []
        if len(block) > 8:
            key, block = None, []
    flush()


def parse_label_text(text: str) -> LabelProductDraft:
    """Return only explicit candidates. Conflicting candidates stay empty."""
    rows = [" ".join(unicodedata.normalize("NFC", line).split())
            for line in text.splitlines()]
    candidates: dict[str, set] = {key: set() for key in (*LABELS, *META)}
    in_100g = False
    for i, row in enumerate(rows):
        if not row:
            continue
        for key, label in META.items():
            match = re.fullmatch(rf"{label}\s*[:=]\s*(.+)", row, FLAGS)
            if not match:
                continue
            value = match.group(1).strip()
            if key == "barcode":
                value = re.sub(r"[ \t-]", "", value)
                if not _valid_gtin(value):
                    continue
            if len(value) <= 160:
                candidates[key].add(value)
        if OTHER_BASIS.search(row):
            in_100g = False
            continue
        if BASIS_HEADER.fullmatch(row):
            in_100g = not (TABLE_BASIS.fullmatch(row) and any(OTHER_BASIS.search(previous) for previous in rows[max(0, i - 5):i]))
            continue
        if END_SECTION.search(row):
            in_100g = False
        # A separate per-100-g annotation on the same row is also sufficient.
        explicit = re.search(rf"\s*\(?{BASIS}\)?\s*$", row, FLAGS)
        if explicit:
            row = row[:explicit.start()].strip().rstrip(":").strip()
        if not (in_100g or explicit):
            continue
        for key, label in LABELS.items():
            if key == "calories_per_100g":
                # Accept kcal alone or an explicitly labelled kJ/kcal pair.
                pattern = rf"{label}{SEP}(?:\d{{1,5}}(?:[.,]\d{{1,4}})?\s*{KJ}\s*[/,;]?\s*)?{NUMBER}\s*{KCAL}"
                limit = 900
            else:
                pattern = rf"{label}{SEP}{NUMBER}\s*{GRAM}"
                limit = 100
            match = re.fullmatch(pattern, row, FLAGS)
            if match:
                value = float(match.group(1).replace(",", "."))
                if 0 <= value <= limit:
                    candidates[key].add(value)
    _wrapped_candidates(rows, candidates)
    return LabelProductDraft(**{
        key: next(iter(values)) if len(values) == 1 else None
        for key, values in candidates.items()
    })
