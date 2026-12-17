"""Nomenclatura vial colombiana: reconoce nombres como "Calle 72", "Cra 54B" o
"Cl 72 # 54-80" y genera sus alias.

Este módulo lo usan el índice de búsqueda (alias de calles) y las pruebas. La app
Android tendrá una versión en Kotlin con las mismas reglas y los mismos casos de
prueba (ver tests/test_nomenclature.py).
"""
from __future__ import annotations

import re
import unicodedata
from dataclasses import dataclass

# Tipo de vía normalizado -> formas en que se escribe. La primera es el nombre largo.
STREET_KINDS: dict[str, tuple[str, ...]] = {
    "CL": ("calle", "cl", "cll", "clle", "cal"),
    "KR": ("carrera", "cra", "cr", "kra", "kr", "carrea", "crr"),
    "DG": ("diagonal", "dg", "diag"),
    "TV": ("transversal", "tv", "tr", "transv", "trans"),
    "AV": ("avenida", "av", "avda"),
    "CIR": ("circular", "cir", "circ"),
}

_KIND_BY_FORM = {form: kind for kind, forms in STREET_KINDS.items() for form in forms}

# "54", "54B", "54 B", "54Bis", "54 bis A", "54A sur"
# Una letra suelta solo cuenta si no la sigue otra letra ("54 no." no es "54N").
_NUMBER = r"(\d{1,3})\s*([a-z](?![a-z]))?\s*(bis)?\s*([a-z](?![a-z]))?"
_STREET_RE = re.compile(rf"^\s*([a-z]+)\.?\s*{_NUMBER}\s*(sur|este)?\b")
# "# 54-80", "No. 54 - 80", "n 54B 80"
_PLATE_RE = re.compile(
    r"(?:#|\bno\b\.?|\bn\b\.?|\bnumero\b)\s*" + _NUMBER + r"\s*[-\s]\s*(\d{1,3})"
)


def fold(text: str) -> str:
    """Minúsculas y sin tildes, para comparar."""
    norm = unicodedata.normalize("NFKD", text.lower())
    return "".join(c for c in norm if not unicodedata.combining(c))


@dataclass(frozen=True)
class StreetName:
    kind: str  # CL, KR, DG, TV, AV, CIR
    number: str  # "54B", "72", "54BISA"
    suffix: str = ""  # "SUR", "ESTE" o ""

    @property
    def long_name(self) -> str:
        name = f"{STREET_KINDS[self.kind][0].capitalize()} {self.number}"
        return f"{name} {self.suffix.capitalize()}" if self.suffix else name


@dataclass(frozen=True)
class Address:
    street: StreetName
    cross_number: str  # número de la vía que cruza ("72" en "Cra 54 # 72-80")
    meters: int  # placa: distancia aproximada desde la esquina


def _number(groups: tuple[str | None, ...]) -> str:
    digits, letter, bis, letter2 = groups
    out = digits + (letter or "").upper()
    if bis:
        out += "BIS" + (letter2 or "").upper()
    return out


# "Avenida Calle 72", "Av. Carrera 46": la avenida conserva su nomenclatura de calle/carrera.
_AVENUE_PREFIX = re.compile(r"^\s*(avenida|avda|av)\.?\s+(?=(calle|cl|cll|carrera|cra|kra|kr|cr|diagonal|dg|transversal|tv)\b)")


def parse_street(text: str) -> StreetName | None:
    """Reconoce el tipo y número de una vía. Devuelve None si no es nomenclatura."""
    m = _STREET_RE.match(_AVENUE_PREFIX.sub("", fold(text)))
    if not m:
        return None
    kind = _KIND_BY_FORM.get(m.group(1))
    if kind is None:
        return None
    suffix = (m.group(6) or "").upper()
    return StreetName(kind, _number(m.groups()[1:5]), suffix)


def parse_address(text: str) -> Address | None:
    """Reconoce direcciones del tipo "Cra 54 # 72-80"."""
    street = parse_street(text)
    if street is None:
        return None
    m = _PLATE_RE.search(fold(text))
    if not m:
        return None
    return Address(street, _number(m.groups()[0:4]), int(m.group(5)))


def aliases(name: str) -> list[str]:
    """Formas alternativas con las que alguien podría buscar una vía."""
    street = parse_street(name)
    if street is None:
        return []
    forms = STREET_KINDS[street.kind]
    tail = street.number + (f" {street.suffix}" if street.suffix else "")
    out = {f"{form} {tail}" for form in forms}
    out.add(f"{street.kind} {tail}")
    out.discard(fold(name))
    return sorted(out)
