import json
import ast
import os
import shutil


def process_dart_file(input_file):
    with open(input_file, "r", encoding="utf-8") as file:
        content = file.read()

    start = content.index("const crowdin = ")
    end = content.rindex("};")
    crowdin_json = content[start + len("const crowdin = ") : end + 1]
    crowdin_json = crowdin_json.replace("\\$", "$")

    crowdin_dict = ast.literal_eval(crowdin_json)

    for locale, translations in crowdin_dict.items():
        json_content = json.dumps(translations, ensure_ascii=False, indent=2)

        output_dir = os.path.join("./trosic", locale)
        os.makedirs(output_dir, exist_ok=True)
        output_file = os.path.join(output_dir, "trosic.json")

        with open(output_file, "w", encoding="utf-8") as file:
            file.write(json_content)

    # Zip the trosic folder
    shutil.make_archive("trosic", "zip", "./trosic")

    # Remove the trosic folder
    shutil.rmtree("./trosic")


# Usage
input_file = "../lib/languages/crowdin.dart"
process_dart_file(input_file)
