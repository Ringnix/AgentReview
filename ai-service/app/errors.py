class LlmError(Exception):
    """Categorized failure safe to return through the internal review API."""

    def __init__(self, code: str, message: str):
        super().__init__(message)
        self.code = code
        self.message = message
