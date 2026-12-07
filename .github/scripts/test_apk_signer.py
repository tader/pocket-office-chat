import unittest
from apk_signer import require_publisher

class PublisherTest(unittest.TestCase):
    def test_supported_formats_and_complete_signer_set(self):
        expected = 'a' * 64
        for prefix in ['Signer #1', 'V3.0 Signer:', 'V2 Signer:']:
            require_publisher(prefix + ' certificate SHA-256 digest: ' + expected.upper(), expected)
        require_publisher('Signer #1 certificate SHA-256 digest: '+expected+'\nV3.0 Signer: certificate SHA-256 digest: '+expected, expected)
        for report in ['', 'Signer #1 certificate SHA-256 digest: '+'b'*64, 'prefix Signer #1 certificate SHA-256 digest: '+expected, 'Signer #1 certificate SHA-256 digest: '+expected+'\nSigner #2 certificate SHA-256 digest: '+'b'*64]:
            with self.assertRaises(ValueError):
                require_publisher(report, expected)

if __name__ == '__main__':
    unittest.main()
