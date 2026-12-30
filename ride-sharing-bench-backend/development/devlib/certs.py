# Copyright 2026 Dr. Juergen A. Reiss
# SPDX-License-Identifier: EUPL-1.2
"""Local dev CA plus a wildcard certificate for *.<domain>, generated once.

Import certs/dev-ca.crt into your browser (as an authority) once; the backend trusts it via
the "dev-ca" Spring SSL bundle (application-dev.yaml). The CA key never leaves certs/
(git-ignored).
"""
import datetime
from pathlib import Path

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.x509.oid import ExtendedKeyUsageOID, NameOID


def _write_key(path: Path, key: rsa.RSAPrivateKey) -> None:
    path.write_bytes(
        key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.TraditionalOpenSSL,
                          serialization.NoEncryption())
    )
    path.chmod(0o600)


def _load_key(path: Path) -> rsa.RSAPrivateKey:
    return serialization.load_pem_private_key(path.read_bytes(), password=None)  # type: ignore[return-value]


def ensure_certificates(cert_dir: Path, domain: str) -> tuple[Path, Path, Path]:
    """Returns (ca_crt, tls_crt, tls_key); creates whatever is missing."""
    cert_dir.mkdir(parents=True, exist_ok=True)
    now = datetime.datetime.now(datetime.timezone.utc)
    ca_crt, ca_key = cert_dir / "dev-ca.crt", cert_dir / "dev-ca.key"
    tls_crt, tls_key = cert_dir / f"{domain}.crt", cert_dir / f"{domain}.key"

    if not ca_crt.exists():
        print(f"  creating local dev CA {ca_crt}")
        key = rsa.generate_private_key(public_exponent=65537, key_size=4096)
        name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "ride-sharing-bench local dev CA")])
        cert = (
            x509.CertificateBuilder()
            .subject_name(name)
            .issuer_name(name)
            .public_key(key.public_key())
            .serial_number(x509.random_serial_number())
            .not_valid_before(now - datetime.timedelta(minutes=5))
            .not_valid_after(now + datetime.timedelta(days=3650))
            .add_extension(x509.BasicConstraints(ca=True, path_length=0), critical=True)
            .add_extension(
                x509.KeyUsage(digital_signature=False, content_commitment=False, key_encipherment=False,
                              data_encipherment=False, key_agreement=False, key_cert_sign=True, crl_sign=True,
                              encipher_only=False, decipher_only=False),
                critical=True,
            )
            .add_extension(x509.SubjectKeyIdentifier.from_public_key(key.public_key()), critical=False)
            .sign(key, hashes.SHA256())
        )
        _write_key(ca_key, key)
        ca_crt.write_bytes(cert.public_bytes(serialization.Encoding.PEM))
        tls_crt.unlink(missing_ok=True)  # must be re-issued by the new CA

    if not tls_crt.exists():
        print(f"  issuing wildcard certificate for *.{domain}")
        ca_cert = x509.load_pem_x509_certificate(ca_crt.read_bytes())
        ca_private = _load_key(ca_key)
        key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        cert = (
            x509.CertificateBuilder()
            .subject_name(x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, f"*.{domain}")]))
            .issuer_name(ca_cert.subject)
            .public_key(key.public_key())
            .serial_number(x509.random_serial_number())
            .not_valid_before(now - datetime.timedelta(minutes=5))
            # 825 days: the maximum browsers still accept for a leaf certificate.
            .not_valid_after(now + datetime.timedelta(days=825))
            .add_extension(x509.SubjectAlternativeName([x509.DNSName(f"*.{domain}"), x509.DNSName(domain)]),
                           critical=False)
            .add_extension(x509.ExtendedKeyUsage([ExtendedKeyUsageOID.SERVER_AUTH]), critical=False)
            .add_extension(x509.BasicConstraints(ca=False, path_length=None), critical=True)
            .add_extension(x509.AuthorityKeyIdentifier.from_issuer_public_key(ca_cert.public_key()), critical=False)
            .sign(ca_private, hashes.SHA256())
        )
        _write_key(tls_key, key)
        tls_crt.write_bytes(cert.public_bytes(serialization.Encoding.PEM))

    return ca_crt, tls_crt, tls_key
