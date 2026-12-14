package org.ubee.beeflow.engine.orchestration;

import org.ubee.beeflow.engine.imf.ImfContext;
import org.ubee.beeflow.engine.spi.RuleEvaluator;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Declarative boolean rule expression over an {@link ImfContext}.
 *
 * <p>Supports single comparisons ({@code enrichedData.customer.score >= 700}) as well as compound
 * boolean expressions using {@code &&}, {@code ||}, {@code !}, and parentheses {@code (...)}.
 *
 * <p>A path that is missing (or crosses a non-map value) only satisfies {@code == null}; every
 * other comparison against it is false. Numbers compare as {@link BigDecimal}; ordering operators
 * on non-numbers are false.
 */
public final class ImfRuleExpression {

  private static final Pattern NUMBER = Pattern.compile("-?\\d+(?:\\.\\d+)?");

  private final ExprNode root;

  private ImfRuleExpression(ExprNode root) {
    this.root = root;
  }

  public static RuleEvaluator evaluator() {
    return new RuleEvaluator() {
      @Override
      public boolean evaluate(String expression, ImfContext ctx) {
        return ImfRuleExpression.parse(expression).evaluate(ctx);
      }

      @Override
      public void validate(String expression) {
        ImfRuleExpression.parse(expression);
      }
    };
  }

  /** @throws IllegalArgumentException if {@code expr} is not a valid rule expression */
  public static ImfRuleExpression parse(String expr) {
    if (expr == null || expr.isBlank()) {
      throw malformed(expr);
    }
    List<Token> tokens = tokenize(expr);
    Parser parser = new Parser(tokens, expr);
    ExprNode node = parser.parseOr();
    if (!parser.isAtEnd()) {
      throw malformed(expr);
    }
    return new ImfRuleExpression(node);
  }

  public boolean evaluate(ImfContext ctx) {
    return root.eval(ctx);
  }

  private sealed interface ExprNode permits OrNode, AndNode, NotNode, ComparisonNode {
    boolean eval(ImfContext ctx);
  }

  private record OrNode(ExprNode left, ExprNode right) implements ExprNode {
    @Override
    public boolean eval(ImfContext ctx) {
      return left.eval(ctx) || right.eval(ctx);
    }
  }

  private record AndNode(ExprNode left, ExprNode right) implements ExprNode {
    @Override
    public boolean eval(ImfContext ctx) {
      return left.eval(ctx) && right.eval(ctx);
    }
  }

  private record NotNode(ExprNode operand) implements ExprNode {
    @Override
    public boolean eval(ImfContext ctx) {
      return !operand.eval(ctx);
    }
  }

  private enum Op {
    EQ,
    NE,
    GT,
    GE,
    LT,
    LE
  }

  private record ComparisonNode(boolean requestRoot, List<String> keys, Op op, Object literal)
      implements ExprNode {
    @Override
    public boolean eval(ImfContext ctx) {
      Object value = resolve(requestRoot ? ctx.getRequestData() : ctx.getEnrichedData());
      if (literal == null) {
        return switch (op) {
          case EQ -> value == null;
          case NE -> value != null;
          default -> false;
        };
      }
      if (value == null) {
        return false;
      }
      if (literal instanceof BigDecimal expected) {
        return compareNumber(value, expected);
      }
      return switch (op) {
        case EQ -> literal.equals(value);
        case NE -> !literal.equals(value);
        default -> false;
      };
    }

    private Object resolve(Map<String, Object> root) {
      Object current = root;
      for (String key : keys) {
        if (!(current instanceof Map<?, ?> map)) {
          return null;
        }
        current = map.get(key);
      }
      return current;
    }

    private boolean compareNumber(Object value, BigDecimal expected) {
      BigDecimal actual = toBigDecimal(value);
      if (actual == null) {
        return op == Op.NE;
      }
      int cmp = actual.compareTo(expected);
      return switch (op) {
        case EQ -> cmp == 0;
        case NE -> cmp != 0;
        case GT -> cmp > 0;
        case GE -> cmp >= 0;
        case LT -> cmp < 0;
        case LE -> cmp <= 0;
      };
    }

    private static BigDecimal toBigDecimal(Object value) {
      if (value instanceof BigDecimal bd) {
        return bd;
      }
      if (!(value instanceof Number n)) {
        return null;
      }
      try {
        return new BigDecimal(n.toString());
      } catch (NumberFormatException e) {
        return null;
      }
    }
  }

  private enum TokenType {
    LPAREN,
    RPAREN,
    AND,
    OR,
    NOT,
    OP,
    STRING,
    ATOM
  }

  private record Token(TokenType type, String text) {}

  private static List<Token> tokenize(String expr) {
    List<Token> tokens = new ArrayList<>();
    int i = 0;
    int len = expr.length();
    while (i < len) {
      char c = expr.charAt(i);
      if (Character.isWhitespace(c)) {
        i++;
        continue;
      }
      if (c == '(') {
        tokens.add(new Token(TokenType.LPAREN, "("));
        i++;
      } else if (c == ')') {
        tokens.add(new Token(TokenType.RPAREN, ")"));
        i++;
      } else if (c == '&' && i + 1 < len && expr.charAt(i + 1) == '&') {
        tokens.add(new Token(TokenType.AND, "&&"));
        i += 2;
      } else if (c == '|' && i + 1 < len && expr.charAt(i + 1) == '|') {
        tokens.add(new Token(TokenType.OR, "||"));
        i += 2;
      } else if (c == '=' && i + 1 < len && expr.charAt(i + 1) == '=') {
        tokens.add(new Token(TokenType.OP, "=="));
        i += 2;
      } else if (c == '!' && i + 1 < len && expr.charAt(i + 1) == '=') {
        tokens.add(new Token(TokenType.OP, "!="));
        i += 2;
      } else if (c == '!') {
        tokens.add(new Token(TokenType.NOT, "!"));
        i++;
      } else if (c == '>' && i + 1 < len && expr.charAt(i + 1) == '=') {
        tokens.add(new Token(TokenType.OP, ">="));
        i += 2;
      } else if (c == '<' && i + 1 < len && expr.charAt(i + 1) == '=') {
        tokens.add(new Token(TokenType.OP, "<="));
        i += 2;
      } else if (c == '>' || c == '<') {
        tokens.add(new Token(TokenType.OP, String.valueOf(c)));
        i++;
      } else if (c == '\'' || c == '"') {
        char quote = c;
        int start = i + 1;
        StringBuilder sb = new StringBuilder();
        i = start;
        boolean closed = false;
        while (i < len) {
          char ch = expr.charAt(i);
          if (ch == '\\' && i + 1 < len) {
            sb.append(expr.charAt(i + 1));
            i += 2;
          } else if (ch == quote) {
            closed = true;
            i++;
            break;
          } else {
            sb.append(ch);
            i++;
          }
        }
        if (!closed) {
          throw malformed(expr);
        }
        tokens.add(new Token(TokenType.STRING, sb.toString()));
      } else {
        int start = i;
        while (i < len) {
          char ch = expr.charAt(i);
          if (Character.isWhitespace(ch)
              || ch == '('
              || ch == ')'
              || ch == '&'
              || ch == '|'
              || ch == '!'
              || ch == '='
              || ch == '>'
              || ch == '<') {
            break;
          }
          i++;
        }
        if (i == start) {
          throw malformed(expr);
        }
        tokens.add(new Token(TokenType.ATOM, expr.substring(start, i)));
      }
    }
    return tokens;
  }

  private static final class Parser {
    private static final Pattern PATH_PATTERN =
        Pattern.compile("(requestData|enrichedData)((?:\\.[A-Za-z0-9_]+)+)");

    private final List<Token> tokens;
    private final String raw;
    private int pos;

    Parser(List<Token> tokens, String raw) {
      this.tokens = tokens;
      this.raw = raw;
    }

    boolean isAtEnd() {
      return pos >= tokens.size();
    }

    Token peek() {
      return isAtEnd() ? null : tokens.get(pos);
    }

    Token consume() {
      if (isAtEnd()) {
        throw malformed(raw);
      }
      return tokens.get(pos++);
    }

    ExprNode parseOr() {
      ExprNode left = parseAnd();
      while (peek() != null && peek().type() == TokenType.OR) {
        consume();
        left = new OrNode(left, parseAnd());
      }
      return left;
    }

    ExprNode parseAnd() {
      ExprNode left = parseUnary();
      while (peek() != null && peek().type() == TokenType.AND) {
        consume();
        left = new AndNode(left, parseUnary());
      }
      return left;
    }

    ExprNode parseUnary() {
      if (peek() != null && peek().type() == TokenType.NOT) {
        consume();
        return new NotNode(parseUnary());
      }
      return parsePrimary();
    }

    ExprNode parsePrimary() {
      Token next = peek();
      if (next == null) {
        throw malformed(raw);
      }
      if (next.type() == TokenType.LPAREN) {
        consume();
        ExprNode inner = parseOr();
        if (peek() == null || peek().type() != TokenType.RPAREN) {
          throw malformed(raw);
        }
        consume();
        return inner;
      }
      return parseComparison();
    }

    ExprNode parseComparison() {
      Token pathToken = consume();
      if (pathToken.type() != TokenType.ATOM) {
        throw malformed(raw);
      }
      var matcher = PATH_PATTERN.matcher(pathToken.text());
      if (!matcher.matches()) {
        throw malformed(raw);
      }
      boolean requestRoot = matcher.group(1).equals("requestData");
      List<String> keys = List.of(matcher.group(2).substring(1).split("\\."));

      Token opToken = consume();
      if (opToken.type() != TokenType.OP) {
        throw malformed(raw);
      }
      Op op = parseOp(opToken.text());

      Token literalToken = consume();
      Object literal = parseLiteral(literalToken, raw);
      return new ComparisonNode(requestRoot, keys, op, literal);
    }

    private static Op parseOp(String token) {
      return switch (token) {
        case "==" -> Op.EQ;
        case "!=" -> Op.NE;
        case ">" -> Op.GT;
        case ">=" -> Op.GE;
        case "<" -> Op.LT;
        default -> Op.LE;
      };
    }

    private static Object parseLiteral(Token token, String expr) {
      if (token.type() == TokenType.STRING) {
        return token.text();
      }
      if (token.type() != TokenType.ATOM) {
        throw malformed(expr);
      }
      String text = token.text();
      return switch (text) {
        case "true" -> Boolean.TRUE;
        case "false" -> Boolean.FALSE;
        case "null" -> null;
        default -> {
          if (NUMBER.matcher(text).matches()) {
            yield new BigDecimal(text);
          }
          throw malformed(expr);
        }
      };
    }
  }

  private static IllegalArgumentException malformed(String expr) {
    return new IllegalArgumentException("Malformed rule expression: '" + expr + "'");
  }
}
