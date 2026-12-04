# Mini help, printed once per boot.
if [ ! -f /run/.help-shown ]; then
    : > /run/.help-shown
    /usr/local/bin/help 2>/dev/null || true
fi

# tty1 = Chess mode, tty2+ = terminal shell.
TTY=$(tty 2>/dev/null)
case "$TTY" in
  /dev/tty1)
    echo ""
    echo "=== Chess mode (tty1) ==="
    echo "Super+Enter / Alt+Tab / Super+Right -> terminal (tty2)"
    echo "Super+Left -> chess (tty1)"
    echo "Type 'shell' to open shell here, 'chess' to start gnuchess."
    echo ""
    if command -v gnuchess >/dev/null 2>&1; then
      echo "Starting gnuchess... (type 'quit' to exit to shell)"
      gnuchess -m 2>/dev/null || true
    else
      echo "gnuchess not installed. Use: apk add gnuchess"
    fi
    ;;
esac