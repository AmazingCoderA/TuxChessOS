#include <cstdlib>
int main(int argc, char** argv) {
    (void)argc; (void)argv;
    // Minimal Windows launcher for people who already have Java installed.
    return std::system("java -jar \"chessos-java.jar\"");
}
