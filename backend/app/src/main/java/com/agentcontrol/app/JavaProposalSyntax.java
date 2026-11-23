package com.agentcontrol.app;

import com.sun.source.util.JavacTask;
import java.io.IOException;
import java.io.StringWriter;
import java.net.URI;
import java.util.List;
import javax.tools.Diagnostic.Kind;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

final class JavaProposalSyntax {
    private JavaProposalSyntax() {}

    static Result check(String source) throws IOException {
        var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) throw new IOException("Java syntax checker requires a JDK");
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        var file = new SimpleJavaFileObject(URI.create("string:///Proposal.java"), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return source;
            }
        };
        try (var files = compiler.getStandardFileManager(diagnostics, null, null)) {
            var task = (JavacTask) compiler.getTask(new StringWriter(), files, diagnostics,
                    List.of("-proc:none", "--release", "21"), null, List.of(file));
            for (var unit : task.parse()) {
                // Force parsing without type resolution, class generation or application execution.
            }
        }
        var errors = diagnostics.getDiagnostics().stream().filter(item -> item.getKind() == Kind.ERROR)
                .map(item -> new SyntaxError(item.getLineNumber(), item.getColumnNumber(), item.getCode())).toList();
        return new Result(errors.isEmpty() ? "PASS" : "FAIL", errors);
    }

    record SyntaxError(long line, long column, String code) {}
    record Result(String status, List<SyntaxError> errors) {}
}
