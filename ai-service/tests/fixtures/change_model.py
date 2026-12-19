"""Local OpenAI-compatible fixture for the browser change report test."""

import argparse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json


class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        request = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        result = {"issues": []}
        if "evidence_ids" in request["messages"][0]["content"]:
            change = json.loads(request["messages"][1]["content"])
            evidence_id = next(key for key, row in change["evidence"].items()
                               if row["revision"] == "target" and row["text"].strip() == "return 42")
            assert change["evidence"][evidence_id]["symbol"]["name"] == "Service.answer"
            assert any(test["path"] == "test_client.py"
                       for side in change["impact"] for test in side["test_candidates"])
            result = {"findings": [{"risk": "HIGH", "title": "返回值契约变化",
                                    "reason": "调用方仍依赖旧返回值，建议先运行推荐测试。",
                                    "evidence_ids": [evidence_id]}]}
        payload = json.dumps({
            "id": "fixture", "object": "chat.completion", "created": 1, "model": request["model"],
            "choices": [{"index": 0, "finish_reason": "stop",
                         "message": {"role": "assistant", "content": json.dumps(result)}}],
        }).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=18894)
    args = parser.parse_args()
    with ThreadingHTTPServer(("127.0.0.1", args.port), Handler) as server:
        server.serve_forever()
