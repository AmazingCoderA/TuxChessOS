# Mini help, printed once per boot right after login.
if [ ! -f /run/.help-shown ]; then
    : > /run/.help-shown
    /usr/local/bin/help
fi
