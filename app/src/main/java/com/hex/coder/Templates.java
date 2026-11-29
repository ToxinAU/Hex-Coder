package com.hex.coder;

import java.util.LinkedHashMap;
import java.util.Map;

/** Starter files for new projects. */
final class Templates {

    static final String[] NAMES = {"Empty project", "HTML, CSS and JavaScript", "PHP site",
            "Node.js server", "Python script"};

    private Templates() {
    }

    /** Files (path to content) for the template at the given index in NAMES. */
    static Map<String, String> files(int index) {
        Map<String, String> f = new LinkedHashMap<>();
        switch (index) {
            case 1:
                f.put("index.html", "<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n"
                        + "  <meta charset=\"UTF-8\">\n"
                        + "  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n"
                        + "  <title>My page</title>\n  <link rel=\"stylesheet\" href=\"style.css\">\n"
                        + "</head>\n<body>\n  <main>\n    <h1>Hello from Hex Coder</h1>\n"
                        + "    <p>Edit this page, or ask the AI to change it.</p>\n"
                        + "    <button id=\"btn\">Tap me</button>\n  </main>\n"
                        + "  <script src=\"script.js\"></script>\n</body>\n</html>\n");
                f.put("style.css", "* { box-sizing: border-box; }\n\nbody {\n  margin: 0;\n"
                        + "  min-height: 100vh;\n  display: grid;\n  place-items: center;\n"
                        + "  font-family: system-ui, sans-serif;\n  background: #f7f7f8;\n"
                        + "  color: #111114;\n}\n\nmain { text-align: center; padding: 24px; }\n\n"
                        + "button {\n  padding: 12px 20px;\n  border: 0;\n  border-radius: 10px;\n"
                        + "  background: #4f46e5;\n  color: #fff;\n  font-size: 16px;\n}\n");
                f.put("script.js", "document.getElementById('btn').addEventListener('click', () => {\n"
                        + "  console.log('Button tapped');\n  alert('Hello!');\n});\n");
                break;
            case 2:
                f.put("index.php", "<?php\n$name = 'Hex Coder';\n?>\n<!DOCTYPE html>\n<html lang=\"en\">\n"
                        + "<head>\n  <meta charset=\"UTF-8\">\n"
                        + "  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n"
                        + "  <title>PHP site</title>\n</head>\n<body>\n"
                        + "  <h1>Hello from <?= htmlspecialchars($name) ?></h1>\n"
                        + "  <p>Server time: <?= date('Y-m-d H:i:s') ?></p>\n</body>\n</html>\n");
                break;
            case 3:
                f.put("server.js", "const http = require('http');\n\n"
                        + "const port = process.env.PORT || 3000;\n"
                        + "const host = process.env.HOST || '127.0.0.1';\n\n"
                        + "http.createServer((req, res) => {\n"
                        + "  res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });\n"
                        + "  res.end('<h1>Hello from Node.js</h1><p>' + new Date().toISOString() + '</p>');\n"
                        + "}).listen(port, host, () => console.log('Listening on ' + host + ':' + port));\n");
                break;
            case 4:
                f.put("main.py", "def main():\n    print('Hello from Hex Coder')\n    for i in range(1, 4):\n"
                        + "        print('Step', i)\n\n\nif __name__ == '__main__':\n    main()\n");
                break;
            default:
                break;
        }
        return f;
    }
}
