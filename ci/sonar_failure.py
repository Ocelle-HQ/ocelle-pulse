"""Report only metric names, numeric values and rule identifiers after a failed scan."""
import json
import os
from pathlib import Path
import re
from urllib.parse import urlencode
from urllib.request import Request, urlopen


def read(endpoint, **params):
    url = 'https://sonarcloud.io/api/' + endpoint + '?' + urlencode(params)
    request = Request(url)
    request.add_unredirected_header('Authorization', 'Bearer ' + os.environ['SONAR_TOKEN'])
    with urlopen(request, timeout=15) as response:
        return json.load(response)


def safe(value):
    text = str(value)
    return text if re.fullmatch(r'[A-Za-z0-9_.-]+(?::[A-Za-z0-9_.-]+)?', text) else '?'


def main():
    report = Path('.scannerwork/report-task.txt')
    if not report.is_file():
        raise SystemExit('No scanner task report was produced.')
    task = dict(s.split('=', 1) for s in report.read_text().splitlines() if '=' in s)
    analysis = read('ce/task', id=task['ceTaskId'])['task']['analysisId']
    gate = read('qualitygates/project_status', analysisId=analysis)['projectStatus']
    print('Gate status', safe(gate['status']), flush=True)
    for condition in gate['conditions']:
        if condition['status'] != 'OK':
            print('Failed condition', safe(condition['metricKey']),
                  'actual', safe(condition.get('actualValue', 'missing')),
                  'threshold', safe(condition.get('errorThreshold', 'missing')), flush=True)
    number = os.getenv('PR_NUMBER', '')
    if number.isdecimal():
        # PR inventory is diagnostic only. Gate decisions use the exact analysis above.
        for endpoint, field, key in [('issues/search', 'issues', 'rule'),
                                     ('hotspots/search', 'hotspots', 'securityCategory')]:
            project = 'componentKeys' if field == 'issues' else 'projectKey'
            params = {project: 'Ocelle-HQ_ocelle-pulse', 'pullRequest': number, 'ps': 50}
            for entry in read(endpoint, **params)[field]:
                print(field, safe(entry.get(key)), 'line', safe(entry.get('line')), flush=True)


if __name__ == '__main__':
    main()
