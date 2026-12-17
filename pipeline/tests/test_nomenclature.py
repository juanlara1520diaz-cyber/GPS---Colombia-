"""Casos de la nomenclatura colombiana. La versión Kotlin de la app debe pasar los mismos."""
import pytest

from nomenclature import Address, StreetName, aliases, parse_address, parse_street


@pytest.mark.parametrize("text, expected", [
    ("Calle 72", StreetName("CL", "72")),
    ("calle 72", StreetName("CL", "72")),
    ("Cra 54B", StreetName("KR", "54B")),
    ("Carrera 54 B", StreetName("KR", "54B")),
    ("Kra. 43", StreetName("KR", "43")),
    ("Cl 72", StreetName("CL", "72")),
    ("Diagonal 33 Sur", StreetName("DG", "33", "SUR")),
    ("Transversal 44", StreetName("TV", "44")),
    ("Calle 45 Bis A", StreetName("CL", "45BISA")),
    ("Calle 72 Barranquilla", StreetName("CL", "72")),
    ("Avenida 19", StreetName("AV", "19")),
    ("Avenida Calle 72", StreetName("CL", "72")),
    ("Av. Carrera 46", StreetName("KR", "46")),
    ("Avenida Carrera 54B", StreetName("KR", "54B")),
])
def test_parse_street(text, expected):
    assert parse_street(text) == expected


@pytest.mark.parametrize("text", ["Vía al Mar", "Avenida Circunvalar", "Autopista al Aeropuerto", "", "72"])
def test_not_nomenclature(text):
    assert parse_street(text) is None


@pytest.mark.parametrize("text, street, cross, meters", [
    ("Cra 54 # 72-80", StreetName("KR", "54"), "72", 80),
    ("Carrera 54 No. 72 - 80", StreetName("KR", "54"), "72", 80),
    ("Cl 72 #54B-12", StreetName("CL", "72"), "54B", 12),
    ("Calle 30 # 1 - 5", StreetName("CL", "30"), "1", 5),
])
def test_parse_address(text, street, cross, meters):
    assert parse_address(text) == Address(street, cross, meters)


def test_address_without_plate_is_not_an_address():
    assert parse_address("Carrera 54") is None


def test_avenue_aliases_include_plain_street():
    assert "cl 72" in aliases("Avenida Calle 72")


def test_aliases():
    a = aliases("Carrera 54")
    assert "cra 54" in a and "KR 54" in a and "kra 54" in a
    assert "carrera 54" not in a  # el nombre original no se repite como alias
    assert aliases("Vía al Mar") == []


def test_long_name():
    assert StreetName("KR", "54B").long_name == "Carrera 54B"
    assert StreetName("DG", "33", "SUR").long_name == "Diagonal 33 Sur"
